package cn.qwenpaw.android;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Disk copy of the last server history per chat, kept for a configurable number of days.
 *
 * <p>Lets a cold start (or a chat evicted from the in-memory LRU) paint the conversation before
 * the network answers. Files live in {@code cacheDir/chats}; the system may reclaim the directory
 * at any time, so every read is optional and the network remains the source of truth.
 */
final class ChatCache {
    private static final String DIR="chats";

    private ChatCache() {}

    static final class Entry {
        final JSONArray messages;
        final long savedAt;
        Entry(JSONArray messages,long savedAt){this.messages=messages;this.savedAt=savedAt;}
    }

    private static File dir(Context context){
        File d=new File(context.getCacheDir(),DIR);
        if(!d.exists())d.mkdirs();
        return d;
    }

    /** Chat ids are UUID-ish already; still sanitise so a hostile id cannot escape the directory. */
    private static File file(Context context,String chatId){
        String safe=chatId.replaceAll("[^A-Za-z0-9._-]","_");
        if(safe.length()>80)safe=safe.substring(0,80);
        return new File(dir(context),Integer.toHexString(chatId.hashCode())+"-"+safe+".json");
    }

    /** Returns the cached history when it is younger than {@code days}; expired files are removed. */
    static Entry read(Context context,String chatId,int days){
        if(days<=0||chatId==null||chatId.isEmpty())return null;
        File f=file(context,chatId);
        if(!f.isFile())return null;
        long savedAt=f.lastModified();
        if(System.currentTimeMillis()-savedAt>days*86400000L){f.delete();return null;}
        try{
            byte[] bytes=java.nio.file.Files.readAllBytes(f.toPath());
            return new Entry(new JSONArray(new String(bytes,StandardCharsets.UTF_8)),savedAt);
        }catch(Exception e){
            f.delete();
            return null;
        }
    }

    /** Writes atomically (temp file + rename) so a kill mid-write cannot leave half a JSON array. */
    static void write(Context context,String chatId,JSONArray messages){
        if(chatId==null||chatId.isEmpty()||messages==null)return;
        File target=file(context,chatId);
        File temp=new File(target.getParentFile(),target.getName()+".tmp"+System.nanoTime());
        try(OutputStream out=new FileOutputStream(temp)){
            out.write(messages.toString().getBytes(StandardCharsets.UTF_8));
        }catch(Exception e){
            temp.delete();
            return;
        }
        if(!temp.renameTo(target)){temp.delete();return;}
        prune(context,daysOf(context));
    }

    /** Refreshes the retention clock without rewriting a megabyte of unchanged history. */
    static void touch(Context context,String chatId,long savedAt){
        File f=file(context,chatId);
        if(f.isFile())f.setLastModified(savedAt);
    }

    static void prune(Context context,int days){
        File[] files=dir(context).listFiles();
        if(files==null)return;
        long cutoff=System.currentTimeMillis()-Math.max(0,days)*86400000L;
        for(File f:files){
            if(!f.isFile())continue;
            if(days<=0||f.lastModified()<cutoff)f.delete();
        }
    }

    static long bytes(Context context){
        File[] files=dir(context).listFiles();
        if(files==null)return 0;
        long total=0;
        for(File f:files)if(f.isFile())total+=f.length();
        return total;
    }

    static void clear(Context context){
        File[] files=dir(context).listFiles();
        if(files==null)return;
        for(File f:files)if(f.isFile())f.delete();
    }

    private static int daysOf(Context context){
        try{return ((PawApplication)context.getApplicationContext()).appPrefs.cacheDays();}
        catch(Exception e){return 0;}
    }
}
