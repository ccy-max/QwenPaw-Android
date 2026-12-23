package cn.qwenpaw.android;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.SystemClock;
import android.os.Looper;
import android.text.Spanned;
import android.text.TextUtils;
import com.google.android.material.button.MaterialButton;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import io.noties.markwon.*;
import java.util.*;
import java.util.regex.*;

public final class MessageAdapter extends RecyclerView.Adapter<MessageAdapter.Holder> {
    private final MainActivity activity;
    private final ChatController c;
    private final Markwon markdown,streamMarkdown;
    /** Rows actually bound; the transcript may hold thousands more above this window. */
    private List<Transcript.Row> rows=new ArrayList<>();
    /** First bound row inside the projected transcript, and its id for stable anchoring. */
    private int windowStart;
    private String windowStartId="";
    private String windowScope="";
    /** Full projected transcript (with tail), kept so jumps and search can reveal hidden rows. */
    private List<Transcript.Row> allRows=new ArrayList<>();
    /** Set by expandWindow so the next update keeps the deliberately smaller start. */
    private boolean keepStartOnNextUpdate;
    static final int INITIAL_PAGE=80, PAGE=40;
    // Rebinding on scroll, grouping or follow changes must not re-parse unchanged Markdown.
    private final Map<String,Spanned> parsedMarkdown=new LinkedHashMap<>(64,0.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Spanned> eldest){return size()>64;}
    };
    private boolean following=true;
    /** The prose view the current bind produced, so streaming can reuse exactly that TextView. */
    private TextView proseCreated;
    /** Debounces the expensive Markdown parse until the stream pauses, not on every delta. */
    private final Handler streamHandler=new Handler(Looper.getMainLooper());
    private Runnable pendingStreamParse;
    /** Projecting the full transcript is O(n); reuse it when revision/running/expanded are unchanged. */
    private int projectionRevision=-1,projectionExpanded=0;
    private boolean projectionRunning;
    private String projectionScope="";
    private int forkRevision=-1;
    private List<Transcript.Row> projectionCache;
    private static final Pattern MERMAID=Pattern.compile("(?m)^\\s*```mermaid[^\\n]*\\n([\\s\\S]*?)^\\s*```\\s*$");
    public MessageAdapter(MainActivity activity,ChatController controller) {
        this.activity=activity;c=controller;
        markdown=ChatMarkdown.create(activity);streamMarkdown=ChatMarkdown.createStream(activity);
    }
    /** The list we are bound to, so update() can patch a live row without rebinding it. */
    private RecyclerView attached;
    @Override public void onAttachedToRecyclerView(RecyclerView view){attached=view;}
    @Override public void onDetachedFromRecyclerView(RecyclerView view){if(attached==view)attached=null;}
    public void update(List<Transcript.Row> source) {
        int revision=c.transcript.revision(),expandedHash=c.expanded.hashCode();
        String scope=c.chat==null?"":Json.str(c.chat,"id");
        List<Transcript.Row> all;
        if(projectionCache!=null&&scope.equals(projectionScope)&&revision==projectionRevision
                &&expandedHash==projectionExpanded&&c.running==projectionRunning){
            all=new ArrayList<>(projectionCache);
        }else{
            all=ProcessGroups.project(source,c.running,c.expanded);
            projectionCache=new ArrayList<>(all);projectionRevision=revision;projectionExpanded=expandedHash;projectionRunning=c.running;projectionScope=scope;
        }
        all.add(new Transcript.Row("list:tail","tail","system"));
        if(scope.equals(windowScope)){
            windowStart=resolveStart(all,windowStart,windowStartId,c.autoFollow,keepStartOnNextUpdate);
        }else{windowScope=scope;windowStart=Math.max(0,all.size()-INITIAL_PAGE);windowStartId="";}
        keepStartOnNextUpdate=false;
        allRows=all;
        List<Transcript.Row> next=new ArrayList<>(all.subList(windowStart,all.size()));
        // A window that is nothing but the tail spacer has no meaningful anchor.
        windowStartId=next.isEmpty()||next.get(0).kind.equals("tail")?"":next.get(0).id;
        List<Transcript.Row> previous=rows;
        boolean followChanged=following!=c.autoFollow;following=c.autoFollow;
        if(forkRevision!=c.forkRevision){forkRevision=c.forkRevision;rows=next;notifyDataSetChanged();return;}

        // Streaming ticks usually only append (or rewrite the last row). Running DiffUtil over the
        // whole transcript every ~60 ms was the main-thread cost behind the laggy scroll.
        int common=0,limit=Math.min(previous.size(),next.size());
        while(common<limit&&previous.get(common).id.equals(next.get(common).id))common++;
        if(common==previous.size()||common==next.size()){
            java.util.List<Integer> changed=new java.util.ArrayList<>();
            for(int i=0;i<common;i++){
                if(followChanged&&ProcessGroups.ui(next.get(i)))continue;
                if(!sameContent(previous.get(i),next.get(i)))changed.add(i);
            }
            rows=next;
            if(followChanged)notifyDataSetChanged();
            else for(int index:changed){Transcript.Row now=next.get(index);if(!patchBound(index,now))notifyItemChanged(index);}
            if(next.size()>previous.size())notifyItemRangeInserted(previous.size(),next.size()-previous.size());
            else if(next.size()<previous.size())notifyItemRangeRemoved(next.size(),previous.size()-next.size());
            return;
        }
        // Rows are inserted into the middle whenever a tool call starts, which used to fall back to
        // DiffUtil over the whole transcript (80+ ms on a long chat). A prefix/suffix split covers
        // that shape in one pass: the unmatched middle is exactly the inserted/removed block.
        int suffix=0;int maxSuffix=limit-common;
        while(suffix<maxSuffix&&previous.get(previous.size()-1-suffix).id.equals(next.get(next.size()-1-suffix).id))suffix++;
        int oldMiddle=previous.size()-common-suffix,newMiddle=next.size()-common-suffix;
        rows=next;
        if(oldMiddle>0)notifyItemRangeRemoved(common,oldMiddle);
        if(newMiddle>0)notifyItemRangeInserted(common,newMiddle);
        for(int i=0;i<common;i++){
            if(followChanged&&ProcessGroups.ui(next.get(i)))continue;
            if(!sameContent(previous.get(i),next.get(i))&&!patchBound(i,next.get(i)))notifyItemChanged(i);
        }
        for(int j=0;j<suffix;j++){
            int before=previous.size()-suffix+j,now=next.size()-suffix+j;
            if(followChanged&&ProcessGroups.ui(next.get(now)))continue;
            if(!sameContent(previous.get(before),next.get(now))&&!patchBound(now,next.get(now)))notifyItemChanged(now);
        }
    }

    /** Field-by-field compare: the old signature() concatenated the whole body once per row per tick. */
    private static boolean sameContent(Transcript.Row a,Transcript.Row b){
        return a.kind.equals(b.kind)&&a.role.equals(b.role)&&a.done==b.done
            &&a.interrupted==b.interrupted&&a.failed==b.failed&&a.turnFailed==b.turnFailed
            &&a.turn==b.turn&&a.delivery==b.delivery&&a.time/60000==b.time/60000
            &&a.text.equals(b.text)&&a.title.equals(b.title)&&a.params.equals(b.params)
            &&a.url.equals(b.url)&&a.messageId.equals(b.messageId)
            &&a.outputPhase.equals(b.outputPhase)&&a.mediaType.equals(b.mediaType)
            &&a.steer.equals(b.steer)&&a.steerReason.equals(b.steerReason);
    }
    public List<Transcript.Row> rows(){return rows;}
    /** Drops parsed spans when the process is under memory pressure; they rebuild on demand. */
    void trimMemory(){parsedMarkdown.clear();projectionCache=null;}
    List<Transcript.Row> allRows(){return allRows;}
    /** Brings a hidden row back into the window; caller re-runs update() to rebind. */
    boolean revealMessageId(String messageId){
        if(messageId==null||messageId.isEmpty())return false;
        for(int i=0;i<allRows.size();i++){
            Transcript.Row row=allRows.get(i);
            if(row.role.equals("user")&&messageId.equals(row.messageId)){
                windowStart=Math.max(0,i-2);windowStartId="";keepStartOnNextUpdate=true;return true;
            }
        }
        return false;
    }
    boolean revealRowId(String rowId){
        if(rowId==null||rowId.isEmpty())return false;
        for(int i=0;i<allRows.size();i++)if(allRows.get(i).id.equals(rowId)){
            windowStart=Math.max(0,i-2);windowStartId="";keepStartOnNextUpdate=true;return true;
        }
        return false;
    }
    int visibleIndexById(String rowId){
        for(int i=0;i<rows.size();i++)if(rows.get(i).id.equals(rowId))return i;
        return -1;
    }
    int visibleIndex(String messageId){
        for(int i=0;i<rows.size();i++)if(rows.get(i).messageId.equals(messageId))return i;
        return -1;
    }
    /**
     * Picks the first bound row. The id anchor keeps the row the user is reading stable when rows
     * appear above (server history after the local page) or vanish (compaction); the size rules
     * then keep the window bounded and never smaller than the initial page.
     */
    static int resolveStart(List<Transcript.Row> all,int start,String firstId,boolean autoFollow,boolean keepStart){
        // While following the live tail, keep the window at the newest page. Anchoring the old
        // first row after older history pages are prepended hid those newly loaded pages.
        if(autoFollow&&!keepStart)return Math.max(0,all.size()-INITIAL_PAGE);
        boolean anchored=false;
        if(firstId!=null&&!firstId.isEmpty()){
            int at=rowIndex(all,firstId);
            if(at>=0&&!all.get(at).kind.equals("tail")){start=at;anchored=true;}
        }
        // No usable anchor (first paint, nothing but the tail, or the row vanished): show the tail
        // page. An explicit expand carries keepStart so it is not immediately undone.
        if(!anchored&&!keepStart)start=Math.max(0,all.size()-INITIAL_PAGE);
        start=Math.max(0,Math.min(start,Math.max(0,all.size()-1)));
        return start;
    }
    private static int rowIndex(List<Transcript.Row> rows,String id){
        for(int i=0;i<rows.size();i++)if(rows.get(i).id.equals(id))return i;
        return -1;
    }
    /** True when rows sit above the current window and can be revealed. */
    boolean canLoadEarlier(){return windowStart>0;}
    /** Reveals one more page above; the caller re-runs update() to rebind. */
    boolean expandWindow(int count){
        if(windowStart<=0)return false;
        windowStart=Math.max(0,windowStart-count);
        windowStartId="";
        keepStartOnNextUpdate=true;
        return true;
    }
    /** Reveals every row currently in memory after an older network page was prepended. */
    void showEarlier(){windowStart=0;windowStartId="";keepStartOnNextUpdate=true;}
    /** Kept as a hook for the follow logic; details now live in a bottom sheet, not inline. */
    void followProcessDetails(ViewGroup group){}
    @Override public int getItemCount(){return rows.size();}
    @Override public Holder onCreateViewHolder(ViewGroup parent,int type){return new Holder(activity.column());}
    @Override public void onViewRecycled(Holder holder){
        destroyDiagrams(holder.box);holder.box.removeAllViews();
        // The prose view died with the children; a stale reference would be written to off-screen.
        holder.streamId="";holder.streamSource="";holder.streamPhase="";holder.streamText=null;
        holder.thinkingId="";holder.thinkingSource="";holder.thinkingText=null;holder.streamFlat=false;
    }
    private void destroyDiagrams(ViewGroup group){for(int i=0;i<group.getChildCount();i++){View v=group.getChildAt(i);if(v instanceof DiagramView d)d.destroy();else if(v instanceof ViewGroup g)destroyDiagrams(g);}}
    @Override public void onBindViewHolder(Holder h,int position) {
        Transcript.Row r=rows.get(position);
        // Streaming fast path: a growing answer used to tear down every view and re-parse the whole
        // message on each tick, which is what made the text arrive in visible lumps. When the row is
        // still the same plain paragraph, only the text is replaced.
        if(h.streamId.equals(r.id)&&h.streamText!=null&&streamCanUpdateInPlace(h,r)){
            patchStream(h,r);
            return;
        }
        destroyDiagrams(h.box);h.box.removeAllViews();
        h.streamId="";h.streamText=null;h.streamSource="";h.streamPhase="";proseCreated=null;
        h.thinkingId="";h.thinkingSource="";h.thinkingText=null;h.streamFlat=false;
        // Holders are recycled across every row kind, and the tail row pins height to 1px.
        // Without resetting here a file row could inherit that and collapse to a sliver.
        h.box.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
        if(r.kind.equals("tail")){
            h.box.setPadding(0,0,0,0);h.box.setBackground(null);h.box.setOnLongClickListener(null);h.box.setOnClickListener(null);
            h.box.setLayoutParams(new RecyclerView.LayoutParams(-1,1));return;
        }
        Ui ui=activity.design;boolean user=r.role.equals("user");
        // Attachment rows are drawn before the user-bubble branch: that branch returns early and
        // no bubble can wrap them, which is why an uploaded picture showed up as a literal "image".
        if(r.kind.equals("file")){
            // Recycled holders leak the previous row's white file-card background and margins into
            // photo rows: the image is aligned to the right, leaving a blank white card behind it.
            h.box.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
            h.box.setBackground(null);
            // Non-user rows line up with the process-step text at 2dp inside the page's 16dp gutter.
        h.box.setPadding(activity.dp(user?48:2),activity.dp(4),activity.dp(user?0:2),activity.dp(8));
            // Same leak as the layout params: gravity and listeners belong to whichever row last
            // used this holder, so a file card could end up right-aligned or open a stale preview.
            h.box.setGravity(user?Gravity.END:Gravity.NO_GRAVITY);
            h.box.setClickable(false);h.box.setOnClickListener(null);h.box.setOnLongClickListener(null);
            renderFileRow(h,r,user,ui);
            return;
        }
        h.box.setPadding(activity.dp(user?48:4),activity.dp(4),activity.dp(user?0:4),activity.dp(8));
        RecyclerView.LayoutParams lp=new RecyclerView.LayoutParams(-1,-2);h.box.setLayoutParams(lp);
        h.box.setBackground(null);h.box.setGravity(user?Gravity.END:Gravity.NO_GRAVITY);h.box.setOnLongClickListener(null);h.box.setOnClickListener(null);h.box.setClickable(false);
        if(user){
            boolean pending=r.delivery==Transcript.Delivery.PENDING, failed=r.delivery==Transcript.Delivery.FAILED;
            // No "你" author line: the right-aligned bubble already makes the sender obvious.
            LinearLayout bubble=ui.column();bubble.setBackground(ui.shape(pending?Ui.SOFT:failed?Ui.DANGER_BG:Ui.TINT,20,pending?Ui.LINE:failed?Ui.DANGER_LINE:Ui.LINE));
            bubble.setPadding(activity.dp(12),activity.dp(8),activity.dp(12),activity.dp(8));
            // A wrapped TextView containing a table/code block can measure to a very narrow column
            // when nested in a wrap_content bubble. Long content gets the available width instead.
            boolean wide=r.text.length()>80||r.text.indexOf('\n')>=0||r.text.contains("```")||r.text.contains("|");
            // MATCH_PARENT (not a computed pixel width) keeps the prose exactly inside the bubble;
            // an oversized wrap child was clipped on the left by the list padding.
            LinearLayout.LayoutParams bubbleParams=new LinearLayout.LayoutParams(wide?-1:-2,-2);
            bubbleParams.gravity=Gravity.END;h.box.addView(bubble,bubbleParams);
            markdown(bubble,r.text,false,r.done||pending||failed);
            LinearLayout meta=messageMeta(r,true,pending,failed);
            if(meta.getChildCount()>0)h.box.addView(meta,new LinearLayout.LayoutParams(-1,-2));
            if(failed){
                LinearLayout retryRow=ui.row();retryRow.setGravity(Gravity.END);retryRow.setPadding(0,activity.dp(4),0,0);
                MaterialButton retry=activity.design.chip("发送失败 · 点按重试","loop",v->activity.retrySend(r));
                activity.design.tone(retry,Color.TRANSPARENT,Ui.DANGER);retryRow.addView(retry);
                h.box.addView(retryRow,new LinearLayout.LayoutParams(-1,-2));
            }
            h.box.setOnLongClickListener(v->{activity.copy(r.text);return true;});
            h.box.setContentDescription(r.text+(pending?"，发送中":failed?"，发送失败，可点按重试":""));
            return;
        }
        if(r.kind.equals("typing")){
            h.box.setPadding(activity.dp(8),activity.dp(6),activity.dp(8),activity.dp(10));h.box.setBackground(null);
            // Animation only: a text label here just adds noise, and the spinner already says "working".
            LinearLayout waiting=ui.row();
            TypingDots dots=new TypingDots(activity,Ui.MUTED,activity.dp(3),activity.dp(5));waiting.addView(dots);
            h.box.addView(waiting);h.box.setContentDescription(waitingLabel(c));
            return;
        }
        if(r.kind.equals("process")){
            h.box.setPadding(0,activity.dp(2),0,activity.dp(2));boolean open=Boolean.parseBoolean(r.params);
            boolean segmentDone=r.done&&!ProcessGroups.turnGroup(r.id);
            LinearLayout pill=ui.row();
            if(segmentDone){
                // A finished segment is no longer a capsule: plain muted text plus a right arrow.
                // No fill, stroke, rounded surface or status glyph; the whole row stays tappable
                // and opens that segment's full-step sheet.
                pill.setPadding(activity.dp(2),0,activity.dp(4),0);
                pill.setBackground(null);
            }else{
                pill.setPadding(activity.dp(10),0,activity.dp(10),0);
                pill.setBackground(ui.shape(Ui.SURFACE,18,Ui.LINE));
            }
            // The capsule summarizes the run, not each step: completed checks green, running
            // spins, cancellation is grey. A failed step keeps its own red row when expanded; it
            // never turns the whole capsule into "执行失败".
            int stateColor=r.failed?Ui.DANGER:r.interrupted?Ui.MUTED:r.done?Ui.SUCCESS:Ui.ACCENT;
            if(!r.done){
                pill.addView(new SpinRing(activity,Ui.ACCENT),new LinearLayout.LayoutParams(activity.dp(15),activity.dp(15)));
            }else if(!segmentDone){
                pill.addView(ui.icon(r.failed?"warning":r.interrupted?"ban":"check",stateColor,17));
            }
            TextView title=ui.text(r.title,13,segmentDone?Ui.MUTED:r.failed?Ui.DANGER:Ui.INK);
            title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            title.setPadding(segmentDone?0:activity.dp(8),0,activity.dp(8),0);
            title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);pill.addView(title);
            if(segmentDone){
                // A finished segment is a single entry point into its full-step sheet.
                pill.addView(ui.icon("right",Ui.MUTED,16));
                pill.setContentDescription(r.title+(r.text.isEmpty()?"":"，"+r.text)+"，点击查看全部步骤");
                pill.setOnClickListener(v->{c.pauseFollow();activity.showProcessOverview(r.id);});
            }else{
                // Running segments and the whole-turn disclosure expand in place. Collapsed
                // points down (more to open); expanded points up (click to fold).
                pill.addView(ui.icon(open?"chevronUp":"chevron",Ui.MUTED,16));
                pill.setContentDescription(r.title+(r.text.isEmpty()?"":"，"+r.text)+(open?"，点击收起":"，点击展开"));
                pill.setOnClickListener(v->{c.pauseFollow();c.setExpanded(r.id,!open);update(c.transcript.rows());activity.followChanged();});
            }
            h.box.addView(pill,new LinearLayout.LayoutParams(-2,activity.dp(38)));return;
        }

        if(r.kind.equals("processMore")){
            renderProcessMore(h,r);return;
        }
        if(r.kind.equals("tool") || r.kind.equals("thinking") || r.kind.equals("plugin") || r.kind.equals("component")) {
            renderProcessRow(h,r);return;
        }
        boolean intermediate=r.outputPhase.equals("intermediate");
        if(intermediate){
            // Intermediate prose speaks for itself; the old chat glyph + 「中间输出」label was
            // extra chrome above every block. Keep only the text and its reading padding.
            h.box.setPadding(activity.dp(2),activity.dp(4),activity.dp(2),activity.dp(4));h.box.setBackground(null);
        }else if(!user){
            LinearLayout author=ui.row();ImageView mark=ui.icon("paw",Ui.ACCENT,24);author.addView(mark);TextView name=ui.heading("QwenPaw",12);name.setPadding(activity.dp(8),0,0,0);author.addView(name);
            if(!r.outputPhase.isEmpty()){TextView phase=ui.text(r.outputPhase.equals("final")?"最终回复":"正在回复",11,Ui.ACCENT);phase.setPadding(activity.dp(8),activity.dp(4),activity.dp(8),activity.dp(4));phase.setBackground(ui.shape(Ui.TINT,8,0));LinearLayout.LayoutParams badge=new LinearLayout.LayoutParams(-2,-2);badge.leftMargin=activity.dp(8);author.addView(phase,badge);}
            h.box.addView(author);ui.gap(h.box,8);
        }
        boolean liveText=!user&&!r.done&&!r.interrupted&&!r.failed;
        if(liveText){
            // One TextView while the answer streams: the row keeps a stable shape, so each delta is a
            // text swap instead of a full rebuild. Final/rich layout (tables, diagrams, actions) is
            // restored as soon as the row is marked done.
            markdownText(h.box,r.text,intermediate,false,!r.done);
        }
        Matcher matcher=MERMAID.matcher(r.text);int end=0;
        if(!liveText)while(matcher.find()) {
            markdown(h.box,r.text.substring(end,matcher.start()),intermediate,r.done);String source=matcher.group(1);
            if(r.done && source.length()<=50000) {
                LinearLayout diagramCard=ui.column();diagramCard.setBackground(ui.shape(Ui.SURFACE,18,Ui.LINE));diagramCard.setClipToOutline(true);ui.gap(diagramCard,6);DiagramView diagram=new DiagramView(activity,source);diagramCard.addView(diagram,new LinearLayout.LayoutParams(-1,activity.dp(250)));
                MaterialButton zoom=ui.button("放大图表 / 查看源码","search",false,v->activity.diagram(source));ui.tone(zoom,Color.TRANSPARENT,Ui.ACCENT);diagramCard.addView(zoom);h.box.addView(diagramCard);ui.gap(h.box,8);
            } else markdown(h.box,"```mermaid\n"+source+"\n```",intermediate,r.done);
            end=matcher.end();
        }
        if(!liveText)markdown(h.box,r.text.substring(end),intermediate,r.done);
        if(!user && r.done&&!intermediate){
            LinearLayout meta=messageMeta(r,false,false,false);
            if(meta.getChildCount()>0)h.box.addView(meta,new LinearLayout.LayoutParams(-1,-2));
        }
        h.box.setOnLongClickListener(v->{activity.copy(r.text);return true;});
        // A live answer with a single prose block is the only shape that can be updated in place;
        // the moment a table, a diagram or the finished badge appears the row is rebuilt. The view
        // is taken from the markdown builder instead of guessed from the child index: an author line
        // followed by a gap spacer meant the prose never sat at position 1.
        if(!user&&!r.done&&!r.interrupted&&!r.failed){
            h.streamId=r.id;h.streamSource=r.text;h.streamPhase=r.outputPhase;h.streamText=proseCreated;h.streamFlat=liveText;
        }
    }
    /** True when the bound view can absorb one more delta without being torn down. */
    private boolean streamCanUpdateInPlace(Holder h,Transcript.Row r){
        return StreamedText.canPatch(r.kind,r.role,r.done,r.interrupted,r.failed,h.streamFlat,h.streamSource,r.text);
    }
    /** Swaps only the prose inside a bound live row. */
    private void patchStream(Holder h,Transcript.Row r){
        h.streamSource=r.text;
        // A token arrives much faster than a person can read. Re-parsing the whole Markdown
        // document on every tick is O(n) per delta and reflows every span; keep the live view as
        // plain text and only format it once the text has been quiet for a moment. Completion
        // rebinds the row through the normal (full) Markdown path.
        h.streamText.setText(r.text);
        scheduleStreamParse(h,r);
    }
    private void scheduleStreamParse(Holder h,Transcript.Row r){
        if(pendingStreamParse!=null)streamHandler.removeCallbacks(pendingStreamParse);
        final String id=r.id,source=r.text;
        pendingStreamParse=()->{
            pendingStreamParse=null;
            if(attached==null||h.streamText==null)return;
            int position=h.getBindingAdapterPosition();
            if(position==RecyclerView.NO_POSITION||position>=rows.size())return;
            Transcript.Row current=rows.get(position);
            if(!current.id.equals(id)||!current.text.equals(source)||!h.streamId.equals(id))return;
            Spanned parsed=(h.streamFlat?streamMarkdown:markdown).toMarkdown(source);
            markdown.setParsedMarkdown(h.streamText,parsed);
        };
        streamHandler.postDelayed(pendingStreamParse,260);
    }
    /**
     * Patches the bound view for {@code position} instead of rebinding it. Streaming used to go
     * through notifyItemChanged, which tore down every child of the row and laid the markdown out
     * again on each delta - the intermediate-output blocks visibly blinked as they grew. Updating
     * the existing TextView keeps the layout stable and the text flowing.
     */
    private boolean patchBound(int position,Transcript.Row r){
        if(attached==null)return false;
        RecyclerView.ViewHolder holder=attached.findViewHolderForAdapterPosition(position);
        if(!(holder instanceof Holder h))return false;
        // Live thinking row: swap only the two-line tail, leaving the spinner and header intact.
        if(r.kind.equals("thinking")&&!r.done&&!r.failed&&!r.interrupted
                &&h.thinkingId.equals(r.id)&&h.thinkingText!=null
                &&StreamedText.canPatchThinking(false,false,false,h.thinkingSource,r.text)){
            h.thinkingSource=r.text;
            h.thinkingText.setText(thinkingTail(r.text));
            return true;
        }
        if(!h.streamId.equals(r.id)||h.streamText==null)return false;
        // A phase change swaps the row chrome (plain intermediate prose -> author line and
        // final/streaming badge), which no text-only patch can reproduce. Force a rebuild.
        if(!java.util.Objects.equals(h.streamPhase,r.outputPhase))return false;
        if(!streamCanUpdateInPlace(h,r))return false;
        patchStream(h,r);
        return true;
    }
    /**
     * An attachment row: a picture becomes a tappable thumbnail, anything else a file card.
     * Both the sender bubble and tool output reach here, so the layout adapts to {@code user}.
     */
    /** "HH:mm" today, "M月d日 HH:mm" this year, full date otherwise. */
    static String clockText(long millis){
        java.time.ZonedDateTime at=java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault());
        java.time.ZonedDateTime now=java.time.ZonedDateTime.now();
        String hm=String.format(java.util.Locale.ROOT,"%02d:%02d",at.getHour(),at.getMinute());
        if(at.toLocalDate().equals(now.toLocalDate())) return hm;
        if(at.getYear()==now.getYear()) return at.getMonthValue()+"月"+at.getDayOfMonth()+"日 "+hm;
        return at.getYear()+"年"+at.getMonthValue()+"月"+at.getDayOfMonth()+"日 "+hm;
    }

    private void renderFileRow(Holder h,Transcript.Row r,boolean user,Ui ui){
        boolean photo=r.mediaType.equals("image")&&!r.url.isEmpty();
        if(photo){
            LinearLayout holder=ui.column();
            ImageView image=new ImageView(activity);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(ui.shape(Ui.SOFT,16,0));
            image.setForeground(ui.shape(Color.TRANSPARENT,16,Ui.LINE));
            image.setClipToOutline(true);
            image.setContentDescription("图片："+r.title);
            // Tapping the picture is the obvious way to see it full size; no extra button needed.
            image.setOnClickListener(v->activity.previewToolImage(c.api(),r.url));
            holder.addView(image,new LinearLayout.LayoutParams(user?activity.dp(200):-1,user?activity.dp(200):activity.dp(200)));
            if(user){
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,-2);
                params.gravity=Gravity.END;
                h.box.addView(holder,params);
            }else h.box.addView(holder,new LinearLayout.LayoutParams(-1,-2));
            activity.loadToolImage(c.api(),r.url,image);
            return;
        }
        h.box.setPadding(activity.dp(12),activity.dp(14),activity.dp(8),activity.dp(14));
        h.box.setBackground(ui.shape(Ui.SURFACE,20,Ui.LINE));
        // Cards are separate RecyclerView items; give each one breathing room outside its background.
        RecyclerView.LayoutParams fileParams=new RecyclerView.LayoutParams(-1,-2);
        fileParams.topMargin=activity.dp(3);fileParams.bottomMargin=activity.dp(3);
        h.box.setLayoutParams(fileParams);
        LinearLayout row=ui.row();ImageView file=ui.icon("file",Ui.ACCENT,44);file.setPadding(activity.dp(10),activity.dp(10),activity.dp(10),activity.dp(10));file.setBackground(ui.shape(Ui.TINT,12,0));row.addView(file);
        String name=r.title==null||r.title.isBlank()?"文件":r.title;
        LinearLayout copy=ui.column();TextView title=ui.heading(name,14);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);copy.addView(title);ui.gap(copy,8);copy.addView(ui.text(user?"你发送的文件":"智能体发来的文件",11,Ui.MUTED));LinearLayout.LayoutParams copyParams=new LinearLayout.LayoutParams(0,-2,1);copyParams.leftMargin=activity.dp(12);row.addView(copy,copyParams);
        if(AttachmentPreview.kind(name)!=AttachmentPreview.Kind.UNSUPPORTED)
            row.addView(ui.button("预览",null,false,v->activity.previewFile(r.url,name)));
        row.addView(ui.iconButton("保存文件："+name,"download",v->activity.saveFile(r.url,name)));
        h.box.addView(row);
    }

    /**
     * Flat single-line process entry, matching the console: glyph, one line of text, an optional
     * caret. File and shell calls no longer become big cards; their detail lives behind the caret so
     * the transcript reads as prose between steps.
     */
    private void renderProcessRow(Holder h,Transcript.Row r){
        Ui ui=activity.design;
        // Plugin and builtin tool calls both carry the tool name in title, so match on the name:
        // keying off kind made plugin-delivered view_image calls fall through to raw JSON.
        String toolName=r.title==null?"":r.title;
        boolean media=(r.kind.equals("tool")||r.kind.equals("plugin"))
            &&(toolName.equals("view_image")||toolName.equals("view_video")||toolName.equals("view_audio"));
        // question_modal blocks the tool call until answered, so it gets a real form rather than JSON.
        boolean survey=(r.kind.equals("tool")||r.kind.equals("plugin"))
            &&toolName.equals("question_modal")&&!r.params.isBlank();
        boolean flat=r.kind.equals("thinking")||r.kind.equals("plugin")||r.kind.equals("component")
            ||r.kind.equals("tool")&&!media;
        h.box.setPadding(activity.dp(12),activity.dp(1),activity.dp(12),activity.dp(1));
        h.box.setBackground(null);
        // Every step is collapsed by default: a running tool already shows a spinner, and expanding
        // it poured raw command JSON into the transcript. Details stay one tap away.
        boolean open=c.expanded.getOrDefault(r.id,false);

        if(survey){renderSurveyRow(h,r);return;}
        if(media){
            // view_image: show the actual picture inline instead of the raw JSON payload.
            LinearLayout body=ui.column();body.setBackground(ui.shape(Ui.SOFT,14,0));
            body.setPadding(activity.dp(10),activity.dp(8),activity.dp(10),activity.dp(10));h.box.addView(body);
            body.addView(mediaHeader(r,open,()->{
                c.pauseFollow();c.setExpanded(r.id,!open);
                if(h.getBindingAdapterPosition()!=RecyclerView.NO_POSITION)notifyItemChanged(h.getBindingAdapterPosition());
                activity.followChanged();
            }));
            if(open)addMediaPreview(body,r);
            return;
        }

        int ink=r.failed?Ui.DANGER:Ui.MUTED;
        LinearLayout header=ui.row();header.setMinimumHeight(activity.dp(38));
        ToolPresentation.Group group=r.kind.equals("thinking")?ToolPresentation.Group.OTHER:ToolPresentation.group(r.title);
        String icon=r.kind.equals("thinking")?"spark":r.kind.equals("plugin")?"plug":r.kind.equals("component")?"component":ToolPresentation.icon(r.title,group);
        // A running step spins where a finished step shows its tool glyph, so "still working" is
        // visible at a glance instead of only in the wording.
        // Matched to the label's cap height on device: 17dp outgrew the 12sp text, 14dp measured
        // 42px against 35px of glyph, so the ring now sits inside the line instead of beside it.
        if(!r.done&&!r.failed&&!r.interrupted)header.addView(stepSpinner(),new LinearLayout.LayoutParams(activity.dp(12),activity.dp(12)));
        else header.addView(ui.icon(icon,ink,17));
        TextView label=ui.text(processLabel(r),12,ink);
        label.setPadding(activity.dp(8),0,activity.dp(6),0);
        label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        boolean detail=hasDetail(r);
        if(detail)header.addView(ui.icon("right",Ui.MUTED,15));
        header.setContentDescription(processLabel(r)+(detail?"，点击查看详情":""));
        if(detail)header.setOnClickListener(v->{
            c.pauseFollow();activity.showProcessDetail(r);
        });
        h.box.addView(header);
        // A thinking step in progress shows its newest two lines in place; tapping the row opens
        // the full chain in the bottom sheet.
        if(r.kind.equals("thinking")&&!r.done&&!r.failed&&!r.interrupted&&!r.text.isBlank()){
            addThinkingPreview(h,h.box,r);
        }
    }

    /**
     * A survey is a conversation-level event, not something the reply "contains": the transcript
     * keeps one quiet line that reopens the sheet, while the pending banner at the top of the chat
     * carries the "go answer" affordance. Rendering the whole form here pushed every later turn off
     * screen and re-rendered it on every stream tick.
     */
    private void renderSurveyRow(Holder h,Transcript.Row r){
        Ui ui=activity.design;
        boolean pending=SurveySheet.pending(r);
        h.box.setPadding(activity.dp(12),activity.dp(3),activity.dp(12),activity.dp(3));
        LinearLayout line=ui.row();
        line.setMinimumHeight(activity.dp(44));
        line.setPadding(activity.dp(12),activity.dp(8),activity.dp(10),activity.dp(8));
        line.setBackground(ui.shape(Ui.SOFT,14,0));
        line.addView(ui.icon("question",pending?Ui.ACCENT:Ui.MUTED,17));
        TextView label=ui.text(SurveySheet.label(r),12,pending?Ui.INK:Ui.MUTED);
        label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(activity.dp(8),0,activity.dp(6),0);
        line.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView action=ui.text(pending?"去回答":"查看",12,pending?Ui.ACCENT:Ui.MUTED);
        action.setTypeface(ui.medium());
        line.addView(action);
        line.setContentDescription(SurveySheet.label(r)+(pending?"，点击作答":"，点击查看"));
        line.setOnClickListener(v->activity.openSurveySheet(r));
        h.box.addView(line);
    }


    /** Footer under an open segment; opens the full timeline for that segment. */
    private void renderProcessMore(Holder h,Transcript.Row r){
        Ui ui=activity.design;
        h.box.setPadding(activity.dp(24),0,activity.dp(12),activity.dp(4));
        h.box.setBackground(null);h.box.setClickable(false);h.box.setOnClickListener(null);
        LinearLayout more=ui.row();more.setMinimumHeight(activity.dp(34));more.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=ui.text("查看全部步骤",12,Ui.MUTED);
        more.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        more.addView(ui.icon("right",Ui.MUTED,14));
        more.setContentDescription("查看全部步骤，打开已处理列表");
        more.setOnClickListener(v->{c.pauseFollow();activity.showProcessOverview(r.params);});
        h.box.addView(more,new LinearLayout.LayoutParams(-1,activity.dp(34)));
    }

    /** Rotating arc marking a step that is still running. */
    private View stepSpinner(){
        return new SpinRing(activity,Ui.ACCENT);
    }

    /**
     * Collapsed preview of a running thinking step: the tail of the reasoning, capped at two lines.
     * Reasoning streams in, so the newest text is the part worth showing; tapping the row header
     * still opens the whole chain.
     */
    private void addThinkingPreview(Holder h,LinearLayout parent,Transcript.Row r){
        // Show the newest text: the beginning of a long reasoning chain is the least useful part.
        String tail=thinkingTail(r.text);
        TextView preview=activity.text(tail,12,Ui.MUTED);
        preview.setMaxLines(2);
        preview.setEllipsize(TextUtils.TruncateAt.START);
        preview.setLineSpacing(activity.dp(3),1);
        preview.setPadding(activity.dp(25),activity.dp(2),activity.dp(6),activity.dp(4));
        parent.addView(preview);
        if(!r.done&&!r.failed&&!r.interrupted){
            h.thinkingId=r.id;h.thinkingSource=r.text;h.thinkingText=preview;
        }
    }

    /**
     * Last {@code limit} characters of streamed reasoning, cut on a word boundary. Rendering the
     * whole string only to clip it made the two-line preview follow the stream at the wrong end.
     */
    static String thinkingTail(String text){
        int limit=320;
        if(text==null)return "";
        if(text.length()<=limit)return text;
        String tail=text.substring(text.length()-limit);
        int space=tail.indexOf(' ');
        if(space>0&&space<40)tail=tail.substring(space+1);
        return "…"+tail;
    }

    /** Whether this row has anything worth expanding into. */
    private static boolean hasDetail(Transcript.Row r){
        if(r.kind.equals("thinking"))return !r.text.isBlank();
        return !r.text.isBlank()||!r.params.isBlank();
    }

    /** One line per step: the tool name (or agent title) plus only non-success states. */
    static String processLabel(Transcript.Row r){
        // The console prints "Thinking" here; we use 思考 because every other label around it is
        // Chinese and the mixed language read as a glitch. The reasoning stays behind the row.
        // Done rows carry no suffix, so the list reads as a sequence of actions rather than states.
        if(r.kind.equals("thinking"))return r.failed?"思考 · 失败":r.interrupted?"思考 · 已中断":!r.done?"思考 · 进行中":"思考";
        // Interrupted rows say so on their own; appending the state again would read "已执行 … 已中断".
        String suffix=r.failed?" · 失败":r.interrupted?" · 已中断":!r.done?" · 处理中":"";
        return ToolCardClassifier.label(r)+suffix;
    }


    /** Header for the view_image card: file name on the left, state and caret on the right. */
    private View mediaHeader(Transcript.Row r,boolean open,Runnable toggle){
        Ui ui=activity.design;
        int ink=r.failed?Ui.DANGER:Ui.ACCENT;
        LinearLayout header=ui.row();header.setMinimumHeight(activity.dp(40));
        header.addView(ui.icon("image",ink,17));
        String path=ToolCardClassifier.field(r.params,"image_path","path","file_path");
        String name=path.isEmpty()?r.title:path.substring(path.lastIndexOf('/')+1);
        TextView label=ui.heading("查看图片 · "+name,13);
        label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(activity.dp(8),0,activity.dp(6),0);
        header.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(ui.icon(open?"chevronUp":"chevron",Ui.MUTED,15));
        header.setContentDescription((open?"收起":"展开")+"图片 "+name);
        header.setOnClickListener(v->toggle.run());
        return header;
    }

    /**
     * Inline image for view_image / desktop_screenshot. The console renders the file the tool read,
     * resolved through the server's preview endpoint, so the user sees the picture rather than JSON.
     */
    private void addMediaPreview(LinearLayout parent,Transcript.Row r){
        Ui ui=activity.design;
        String path=ToolCardClassifier.field(r.params,"image_path","path","file_path","video_path");
        if(path.isEmpty()){
            TextView empty=ui.text("没有可显示的图片路径",11,Ui.MUTED);
            empty.setPadding(0,activity.dp(6),0,activity.dp(2));parent.addView(empty);return;
        }
        ImageView image=new ImageView(activity);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setAdjustViewBounds(true);
        image.setBackground(ui.shape(Ui.SOFT,16,0));
        image.setForeground(ui.shape(Color.TRANSPARENT,16,Ui.LINE));
        image.setClipToOutline(true);
        image.setContentDescription("工具读取的图片，点按放大："+path);
        // Tapping the picture is the obvious gesture; a separate "全屏查看" button was one step too many.
        image.setOnClickListener(v->activity.previewToolImage(c.api(),path));
        parent.addView(image,new LinearLayout.LayoutParams(-1,activity.dp(220)));
        activity.loadToolImage(c.api(),path,image);
    }

    /** Splits markdown into ordered prose/table blocks so wide tables can scroll horizontally. */
    private void markdown(LinearLayout parent,String source,boolean intermediate,boolean cache){
        if(source.isBlank())return;
        for(MarkdownBlocks.Block block:MarkdownBlocks.split(source)){
            if(block.kind()==MarkdownBlocks.Kind.TABLE)tableBlock(parent,block.text(),intermediate,cache);
            else if(block.kind()==MarkdownBlocks.Kind.CODE)codeBlock(parent,block.text(),block.info());
            else markdownText(parent,block.text(),intermediate,cache,false);
        }
    }
    /**
     * Renders a markdown table as a real grid, the way the console does: padded cells, a tinted
     * header row, hairlines between cells, rounded outer border, and horizontal scrolling when the
     * columns are wider than the screen. Markwon's TableSpan packed every row against the borders.
     */
    private void tableBlock(LinearLayout parent,String table,boolean intermediate,boolean cache){
        java.util.List<String[]> rows=new java.util.ArrayList<>();
        int columns=0;boolean header=false;
        String[] lines=table.split("\n",-1);
        for(int i=0;i<lines.length;i++){
            String[] cells=tableCells(lines[i]);
            if(cells.length==0)continue;
            if(i>0&&rows.size()==1&&isTableSeparator(cells)){header=true;continue;}
            rows.add(cells);columns=Math.max(columns,cells.length);
        }
        if(rows.isEmpty())return;
        int screen=activity.getResources().getDisplayMetrics().widthPixels;
        int cellWidth=Math.max(activity.dp(104),(screen-activity.dp(36))/Math.max(1,columns));
        LinearLayout card=activity.design.column();
        card.setBackground(activity.design.shape(Ui.SURFACE,12,Ui.LINE));
        card.setClipToOutline(true);
        for(int r=0;r<rows.size();r++){
            String[] cells=rows.get(r);
            LinearLayout row=activity.design.row();
            for(int c=0;c<columns;c++){
                String value=c<cells.length?cells[c]:"";
                TextView cell=activity.text("",13,Ui.INK);
                cell.setPadding(activity.dp(12),activity.dp(9),activity.dp(12),activity.dp(9));
                cell.setLineSpacing(activity.dp(2),1);
                Spanned parsed=ChatMarkdown.fitCodeToWidth(markdown.toMarkdown(value),cell.getPaint(),cellWidth-activity.dp(24));
                markdown.setParsedMarkdown(cell,parsed);
                if(header&&r==0){
                    cell.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                    cell.setBackgroundColor(Ui.SOFT);
                }
                row.addView(cell,new LinearLayout.LayoutParams(cellWidth,-2));
                if(c<columns-1){
                    View divider=new View(activity);
                    divider.setBackgroundColor(Ui.LINE);
                    row.addView(divider,new LinearLayout.LayoutParams(activity.dp(1),-1));
                }
            }
            card.addView(row,new LinearLayout.LayoutParams(-2,-2));
            if(r<rows.size()-1){
                View divider=new View(activity);
                divider.setBackgroundColor(Ui.LINE);
                card.addView(divider,new LinearLayout.LayoutParams(-1,activity.dp(1)));
            }
        }
        HorizontalScrollView scroll=new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setPadding(0,activity.dp(2),0,activity.dp(2));
        scroll.addView(card);
        parent.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        activity.design.gap(parent,8);
    }
    static String[] tableCells(String line){
        String trimmed=line.trim();
        if(trimmed.length()<2||!trimmed.startsWith("|"))return new String[0];
        if(trimmed.endsWith("|"))trimmed=trimmed.substring(1,trimmed.length()-1);
        else trimmed=trimmed.substring(1);
        String[] parts=trimmed.split("\\|",-1);
        for(int i=0;i<parts.length;i++)parts[i]=parts[i].trim();
        return parts;
    }
    static boolean isTableSeparator(String[] cells){
        for(String cell:cells){
            String value=cell.trim();
            if(!value.matches(":?-{1,}:?"))return false;
        }
        return cells.length>0;
    }
    /**
     * Fenced code gets a fixed-height card with a header (language, copy, expand). Long snippets
     * used to push the whole transcript down; collapsing to nine lines keeps the page readable while
     * the full source stays one tap away.
     */
    private void codeBlock(LinearLayout parent,String code,String language){
        if(code.isBlank())return;
        LinearLayout card=activity.design.column();
        card.setBackground(activity.design.shape(Ui.SURFACE,14,Ui.LINE));
        card.setClipToOutline(true);
        LinearLayout head=activity.design.row();head.setPadding(activity.dp(12),activity.dp(6),activity.dp(6),activity.dp(2));
        TextView label=activity.text(language.isEmpty()?"代码":language,11,Ui.MUTED);
        label.setTypeface(Typeface.MONOSPACE);label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        MaterialButton copy=activity.design.iconButton("复制代码","copy",v->activity.copy(code));
        head.addView(copy,new LinearLayout.LayoutParams(activity.dp(40),activity.dp(40)));
        TextView body=activity.text("",12,Ui.INK);
        body.setTypeface(Typeface.MONOSPACE);body.setText(code);body.setTextIsSelectable(true);
        body.setPadding(activity.dp(12),activity.dp(8),activity.dp(12),activity.dp(10));
        body.setBackground(activity.design.shape(Ui.SOFT,10,0));
        body.setLineSpacing(activity.dp(3),1);body.setMaxLines(9);body.setEllipsize(TextUtils.TruncateAt.END);
        MaterialButton toggle=activity.design.chip("展开",null,null);
        activity.design.tone(toggle,Color.TRANSPARENT,Ui.ACCENT);
        toggle.setOnClickListener(v->{
            boolean expanded=body.getMaxLines()==Integer.MAX_VALUE;
            body.setMaxLines(expanded?9:Integer.MAX_VALUE);
            body.setEllipsize(expanded?TextUtils.TruncateAt.END:null);
            toggle.setText(expanded?"展开":"收起");
        });
        head.addView(toggle,new LinearLayout.LayoutParams(-2,activity.dp(36)));
        card.addView(head);
        LinearLayout.LayoutParams bodyParams=new LinearLayout.LayoutParams(-1,-2);
        bodyParams.setMargins(activity.dp(6),0,activity.dp(6),activity.dp(8));
        card.addView(body,bodyParams);
        parent.addView(card,new LinearLayout.LayoutParams(-1,-2));
        activity.design.gap(parent,8);
    }
    private void markdownText(LinearLayout parent,String source,boolean intermediate,boolean cache,boolean stream){
        if(source.isBlank())return;TextView text=activity.text("",15,MainActivity.INK);text.setTextIsSelectable(true);text.setLinkTextColor(Ui.ACCENT);text.setLineSpacing(activity.dp(4),1);text.setPadding(0,activity.dp(2),0,activity.dp(2));
        Spanned parsed=parsedMarkdown.get(source);if(parsed==null){parsed=(stream?streamMarkdown:markdown).toMarkdown(source);if(cache)parsedMarkdown.put(source,parsed);}
        markdown.setParsedMarkdown(text,parsed);
        text.setHorizontallyScrolling(false);text.setGravity(Gravity.START|Gravity.TOP);
        text.post(()->text.scrollTo(0,0));
        watchSelection(text);parent.addView(text);proseCreated=text;
    }
    private void pauseReading(){c.pauseFollow();activity.followChanged();}
    private void watchSelection(TextView text){text.setCustomSelectionActionModeCallback(new ActionMode.Callback(){
        public boolean onCreateActionMode(ActionMode mode,Menu menu){pauseReading();return true;}
        public boolean onPrepareActionMode(ActionMode mode,Menu menu){return false;}
        public boolean onActionItemClicked(ActionMode mode,MenuItem item){return false;}
        public void onDestroyActionMode(ActionMode mode){}
    });}
    static final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout box;
        /** Streaming reuse slots: which row is bound and the prose view that can be updated in place. */
        String streamId="";String streamSource="";String streamPhase="";TextView streamText;
        /** Live thinking row: its two-line preview can be swapped without rebuilding the spinner. */
        String thinkingId="";String thinkingSource="";TextView thinkingText;boolean streamFlat;
        Holder(LinearLayout box){super(box);this.box=box;}
    }

    /** Copy/retry state and the timestamp share one line under the bubble. */
    private LinearLayout messageMeta(Transcript.Row r,boolean user,boolean pending,boolean failed){
        Ui ui=activity.design;LinearLayout meta=ui.row();
        // Copy button and timestamp sit on one baseline; centered so the 30dp icon button and the
        // 11sp clock no longer look vertically staggered.
        meta.setGravity((user?Gravity.END:Gravity.START)|Gravity.CENTER_VERTICAL);
        meta.setPadding(0,activity.dp(2),0,0);
        if(user&&(pending||failed)){
            int mark=failed?Ui.DANGER:Ui.MUTED;LinearLayout state=ui.row();
            state.setGravity(Gravity.CENTER_VERTICAL);
            if(pending)state.addView(new SpinRing(activity,Ui.MUTED),new LinearLayout.LayoutParams(activity.dp(13),activity.dp(13)));
            else state.addView(ui.icon("warning",mark,14));
            TextView label=ui.text(pending?"发送中…":"发送失败",11,mark);label.setPadding(activity.dp(5),0,0,0);state.addView(label);meta.addView(state);
        }
        // 追发回执：运行中的消息被注入当前回合时显示状态；applied 后回到普通气泡。
        if(user&&r.steer!=null&&!r.steer.isEmpty()){
            boolean bad=r.steer.equals("failed"), unsure=r.steer.equals("unknown");
            int mark=bad?Ui.DANGER:unsure?Ui.WARNING:Ui.MUTED;
            LinearLayout state=ui.row();state.setGravity(Gravity.CENTER_VERTICAL);
            if(r.steer.equals("submitting")||r.steer.equals("accepted"))
                state.addView(new SpinRing(activity,Ui.MUTED),new LinearLayout.LayoutParams(activity.dp(13),activity.dp(13)));
            else if(bad)state.addView(ui.icon("warning",mark,14));
            else state.addView(ui.icon("clock",mark,14));
            String text=r.steer.equals("submitting")?"追发中…"
                :r.steer.equals("accepted")?"已接收，等待下一步"
                :bad?(r.steerReason.isEmpty()?"追发失败 · 点按重试":"追发失败 · 点按重试")
                :"追发状态待确认";
            TextView label=ui.text(text,11,mark);label.setPadding(activity.dp(5),0,0,0);state.addView(label);
            if(bad){
                state.setContentDescription("追发失败，点按重试");
                state.setPadding(activity.dp(4),activity.dp(4),activity.dp(4),activity.dp(4));
                state.setOnClickListener(v->c.retrySteer(r.messageId));
            }
            meta.addView(state);
        }
        if(!pending&&!failed){LinearLayout actions=actionBar(r,user);if(actions!=null)meta.addView(actions);}
        if(r.time>0&&(user||r.outputPhase.equals("final"))){
            TextView clock=ui.text(clockText(r.time),11,Ui.MUTED);
            clock.setPadding(activity.dp(8),0,activity.dp(2),0);meta.addView(clock);
        }
        return meta;
    }

    private LinearLayout actionBar(Transcript.Row row,boolean user){
        Ui ui=activity.design;
        List<MessageActions.Action> actions=new ArrayList<>(activity.messageActions().actions(row,user));
        // Turn fork sits beside Copy on the final reply, matching the web console.
        if(!user&&"text".equals(row.kind)&&"assistant".equals(row.role)&&"final".equals(row.outputPhase)&&activity.canFork(row)){
            actions.add(new MessageActions.Action("builtin.fork","从此轮创建分支","fork",null,(act,source)->act.requestFork(source)));
        }
        if(actions.isEmpty())return null;
        LinearLayout bar=ui.row();bar.setGravity((user?Gravity.END:Gravity.START)|Gravity.CENTER_VERTICAL);
        for(MessageActions.Action action:actions){
            MaterialButton button=ui.iconButton(action.label,action.icon,view->action.handler.run(activity,row));
            // Copy affordances are quiet by design: small and light grey, never competing with the text.
            button.setIconSize(activity.dp(15));button.setLayoutParams(new LinearLayout.LayoutParams(activity.dp(30),activity.dp(30)));ui.tone(button,Color.TRANSPARENT,Ui.MUTED);
            bar.addView(button);
        }
        return bar;
    }


    /** Short, honest status while nothing has streamed yet. */
    private static String waitingLabel(ChatController c){
        String status=c.status==null?"":c.status;
        if(status.contains("压缩"))return "正在压缩上下文…";
        if(status.contains("恢复"))return SystemClock.elapsedRealtime()<c.reconnectVisibleAt?"正在思考…":"正在恢复连接…";
        if(status.contains("重连")||status.contains("中断"))return "连接中断，正在重连…";
        if(status.contains("停止"))return "正在停止…";
        return "正在思考…";
    }

}
