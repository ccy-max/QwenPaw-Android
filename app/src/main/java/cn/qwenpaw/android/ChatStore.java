package cn.qwenpaw.android;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;

/**
 * Local message store, IM-style: the screen can read a chat from here before (or without) the
 * network, and the server refresh is merged into it instead of replacing it.
 *
 * <p>Deliberately a plain {@link SQLiteOpenHelper} rather than Room: the project builds offline
 * and every dependency must already be in the Gradle cache. No encryption, per product choice.
 *
 * <p>Retention is whole-chat and anchored to the last successful sync, so reopening an old
 * conversation keeps it alive; a chat not touched for the configured number of days is dropped.
 */
final class ChatStore extends SQLiteOpenHelper {
    static final String DB="chat-history.db";
    /** v3 keys rows by timestamp+role; volatile ids (and embedded call ids) are ignored. */
    private static final int VERSION=3;
    private boolean vacuumOnOpen;
    /** Rows painted on a cold open before the network answers. */
    static final int COLD_PAGE=60;

    ChatStore(Context context){super(context.getApplicationContext(),DB,null,VERSION);}

    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE messages("
            +"chat_id TEXT NOT NULL,msg_id TEXT NOT NULL,seq INTEGER NOT NULL,"
            +"created_at INTEGER NOT NULL DEFAULT 0,payload TEXT NOT NULL,"
            +"PRIMARY KEY(chat_id,msg_id))");
        db.execSQL("CREATE INDEX idx_messages_chat_seq ON messages(chat_id,seq)");
        db.execSQL("CREATE TABLE chats(chat_id TEXT PRIMARY KEY,last_saved_at INTEGER NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        // Message history is a cache; a schema change may drop it rather than migrate rows.
        db.execSQL("DROP TABLE IF EXISTS messages");
        db.execSQL("DROP TABLE IF EXISTS chats");
        onCreate(db);
        vacuumOnOpen=true;
    }

    @Override public void onOpen(SQLiteDatabase db){
        if(vacuumOnOpen){
            vacuumOnOpen=false;
            try{db.execSQL("VACUUM");}catch(Exception ignored){}
        }
    }

    static String timestampRaw(JSONObject message){
        JSONObject meta=Json.object(message.opt("metadata"));
        if(meta.isNull("timestamp")){
            JSONObject inner=Json.object(meta.opt("metadata"));
            if(!inner.isNull("timestamp"))meta=inner;
        }
        return Json.str(meta,"timestamp");
    }

    /** Server timestamp, used only for ordering/telemetry; ISO-8601 with offset. */
    static long timestampOf(JSONObject message){
        String raw=timestampRaw(message);
        if(!raw.isEmpty()){
            try{return OffsetDateTime.parse(raw).toInstant().toEpochMilli();}catch(Exception ignored){}
        }
        return System.currentTimeMillis();
    }

    /**
     * Stable key for a message. The server regenerates the top-level {@code id} on every read
     * (same content, different uuid), so keying on it made each refresh look like 1300 new rows:
     * the table grew without bound. Content + role + timestamp are stable across reads.
     */
    static String messageId(JSONObject message,int index){
        return messageId(message,index,new java.util.HashMap<>());
    }
    /**
     * Timestamp + role + occurrence is the only stable identity: the server rewrites both the
     * top-level id and ids embedded in tool blocks on every read, so hashing the payload still
     * produced "new" rows and grew the table on each refresh.
     */
    static String messageId(JSONObject message,int index,java.util.Map<String,Integer> occurrences){
        String ts=timestampRaw(message);
        String role=Json.str(message,"role");
        if(!ts.isEmpty()){
            String base="t:"+ts+":"+role;
            int nth=occurrences.merge(base,1,Integer::sum);
            return base+"#"+nth;
        }
        Object content=message.opt("content");
        String stable=role+"\n"+(content==null?"":content.toString());
        try{
            byte[] digest=MessageDigest.getInstance("SHA-1").digest(stable.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder();
            for(int i=0;i<12;i++)hex.append(String.format("%02x",digest[i]));
            return "m-"+hex;
        }catch(Exception e){return "idx-"+index;}
    }

    /**
     * Merges a server history into the local copy: known ids are updated in place, new ids are
     * appended. Rows the server no longer returns (compression, paging) stay local.
     */
    void save(String chatId,JSONArray messages,long now){
        if(chatId==null||chatId.isEmpty()||messages==null)return;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            Set<String> known=new HashSet<>();
            java.util.HashMap<String,Integer> occurrences=new java.util.HashMap<>();
            try(Cursor c=db.rawQuery("SELECT msg_id FROM messages WHERE chat_id=?",new String[]{chatId})){
                while(c.moveToNext())known.add(c.getString(0));
            }
            long seq=0;
            try(Cursor c=db.rawQuery("SELECT MAX(seq) FROM messages WHERE chat_id=?",new String[]{chatId})){
                if(c.moveToFirst())seq=c.getLong(0);
            }
            SQLiteStatement insert=db.compileStatement("INSERT INTO messages(chat_id,msg_id,seq,created_at,payload) VALUES(?,?,?,?,?)");
            try{
            for(int i=0;i<messages.length();i++){
                JSONObject message=messages.optJSONObject(i);
                if(message==null)continue;
                String id=messageId(message,i,occurrences);
                String payload=message.toString();
                long createdAt=timestampOf(message);
                // Completed server messages are immutable; skip rewriting rows we already have.
                if(known.contains(id))continue;
                insert.bindString(1,chatId);insert.bindString(2,id);
                insert.bindLong(3,++seq);insert.bindLong(4,createdAt);insert.bindString(5,payload);
                insert.executeInsert();
                known.add(id);
            }
            }finally{insert.close();}
            ContentValues chat=new ContentValues();
            chat.put("chat_id",chatId);chat.put("last_saved_at",now);
            db.insertWithOnConflict("chats",null,chat,SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    /** Latest {@code limit} rows in insertion order, or null when this chat has no local copy. */
    JSONArray load(String chatId,int limit){
        if(chatId==null||chatId.isEmpty())return null;
        SQLiteDatabase db=getReadableDatabase();
        JSONArray out=new JSONArray();
        try(Cursor c=db.rawQuery("SELECT payload FROM (SELECT payload,seq FROM messages WHERE chat_id=? ORDER BY seq DESC LIMIT ?) ORDER BY seq ASC",
                new String[]{chatId,Integer.toString(limit)})){
            while(c.moveToNext()){
                try{out.put(new JSONObject(c.getString(0)));}catch(Exception ignored){}
            }
        }
        return out.length()==0?null:out;
    }

    int count(String chatId){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM messages WHERE chat_id=?",new String[]{chatId})){
            return c.moveToFirst()?c.getInt(0):0;
        }
    }

    /** Bumps the retention clock without rewriting message rows. */
    void touch(String chatId,long now){
        ContentValues chat=new ContentValues();
        chat.put("chat_id",chatId);chat.put("last_saved_at",now);
        getWritableDatabase().insertWithOnConflict("chats",null,chat,SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Drops chats whose last sync is older than {@code days}; {@code days<=0} clears everything. */
    static long cutoff(int days,long now){return now-days*86400000L;}
    void prune(int days){
        if(days<=0){clear();return;}
        SQLiteDatabase db=getWritableDatabase();
        long cutoff=cutoff(days,System.currentTimeMillis());
        db.beginTransaction();
        try{
            db.execSQL("DELETE FROM messages WHERE chat_id IN (SELECT chat_id FROM chats WHERE last_saved_at<?)",new Object[]{cutoff});
            db.execSQL("DELETE FROM chats WHERE last_saved_at<?",new Object[]{cutoff});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    void clearChat(String chatId){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            db.delete("messages","chat_id=?",new String[]{chatId});
            db.delete("chats","chat_id=?",new String[]{chatId});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    void clear(){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            db.delete("messages",null,null);
            db.delete("chats",null,null);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    static long bytes(Context context){
        File f=context.getDatabasePath(DB);
        long total=f.isFile()?f.length():0;
        File wal=new File(f.getPath()+"-wal");
        if(wal.isFile())total+=wal.length();
        return total;
    }
}
