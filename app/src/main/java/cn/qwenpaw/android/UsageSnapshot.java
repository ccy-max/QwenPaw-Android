package cn.qwenpaw.android;

import org.json.*;
import java.util.Locale;

/** Server-reported context is distinct from the tokens billed for a turn. */
public final class UsageSnapshot {
    public final JSONObject usage, context;
    private UsageSnapshot(JSONObject usage,JSONObject context){this.usage=usage;this.context=context;}
    public static UsageSnapshot parse(JSONObject payload){
        if(payload==null)return null;
        JSONObject u=payload.optJSONObject("usage"),c=payload.optJSONObject("context_usage");
        if(u==null&&c==null)return null;
        return new UsageSnapshot(u==null?new JSONObject():Json.copy(u),c==null?new JSONObject():Json.copy(c));
    }
    public static UsageSnapshot metadata(JSONObject message){
        JSONObject meta=message.optJSONObject("metadata");if(meta==null)return null;
        UsageSnapshot result=parse(meta.optJSONObject("qwenpaw_turn_usage"));
        if(result!=null)return result;
        JSONObject nested=meta.optJSONObject("metadata");
        return nested==null?null:parse(nested.optJSONObject("qwenpaw_turn_usage"));
    }
    /** Whether this snapshot carries a real per-turn usage figure (not just a context estimate). */
    public boolean hasUsage(){
        return usage.length()>0&&(number(usage,"total_tokens")>0||number(usage,"prompt_tokens")>0
            ||number(usage,"last_prompt_tokens")>0||number(usage,"session_cache_eligible_input_tokens")>0);
    }
    /**
     * Folds an incoming snapshot onto the one already on screen.
     *
     * <p>The console stream emits {@code turn_usage} from {@code peek_usage_for_session}, which carries
     * only this turn's {@code cache_read_tokens}/{@code cache_eligible_input_tokens} and no
     * {@code session_cache_*}. Replacing the snapshot outright therefore turned the session cache rate
     * into "unknown" mid-turn — the PC console instead adds the turn onto the previous session totals.
     * This mirrors that accumulation, and keeps the previous usage when the event only reports context.
     */
    public static UsageSnapshot merge(UsageSnapshot previous,UsageSnapshot incoming){
        if(incoming==null)return previous;
        if(previous==null)return incoming;
        JSONObject u=incoming.usage.length()>0?Json.copy(incoming.usage):Json.copy(previous.usage);
        boolean hasSession=u.has("session_cache_observed")&&!u.isNull("session_cache_observed");
        if(!hasSession&&u.optBoolean("cache_observed",false)){
            long read=number(previous.usage,"session_cache_read_tokens")+number(u,"cache_read_tokens");
            long eligible=number(previous.usage,"session_cache_eligible_input_tokens")+number(u,"cache_eligible_input_tokens");
            Json.put(u,"session_cache_read_tokens",read);
            Json.put(u,"session_cache_eligible_input_tokens",eligible);
            Json.put(u,"session_cache_observed",true);
            Json.put(u,"session_cache_hit_rate",eligible>0?100.0*read/eligible:JSONObject.NULL);
        }else if(!hasSession){
            // Cache not reported for this turn: the session aggregate from earlier turns still stands.
            for(String key:new String[]{"session_cache_read_tokens","session_cache_eligible_input_tokens","session_cache_observed","session_cache_hit_rate"})
                if(!u.has(key)&&previous.usage.has(key))Json.put(u,key,previous.usage.opt(key));
        }
        JSONObject c=incoming.context.length()>0?Json.copy(incoming.context):Json.copy(previous.context);
        return new UsageSnapshot(u,c);
    }
    public long limit(long activeLimit){return activeLimit>0?activeLimit:number(context,"max_input_length");}
    public boolean hasContext(){return context.has("estimated_tokens")&&!context.isNull("estimated_tokens")&&context.optDouble("estimated_tokens",-1)>=0;}
    public long tokens(){return number(context,"estimated_tokens");}
    public double percent(long activeLimit){long max=limit(activeLimit);return max>0?Math.min(100,100.0*tokens()/max):0;}
    /**
     * Whether the server reported any cache figure for this session. The hit rate arrives as
     * {@code session_cache_hit_rate}, which the server sends as null when nothing was cache-eligible,
     * so an observed-but-empty session is not a hit rate of 0%. The eligible tokens decide: with no
     * eligible prompt there is no rate to show, and the badge must fall back to "—" instead of 0.
     */
    public boolean hasCache(){
        if(!usage.optBoolean("session_cache_observed",false))return false;
        if(usage.has("session_cache_hit_rate")&&!usage.isNull("session_cache_hit_rate"))return true;
        return number(usage,"session_cache_eligible_input_tokens")>0;
    }
    public double cachePercent(){
        double value=usage.optDouble("session_cache_hit_rate",Double.NaN);
        if(!Double.isFinite(value)){
            long total=number(usage,"session_cache_eligible_input_tokens");
            // A zero denominator used to yield 0, which read as "0% cached" rather than "unknown".
            if(total<=0)return Double.NaN;
            value=100.0*number(usage,"session_cache_read_tokens")/total;
        }
        return Math.max(0,Math.min(100,value));
    }
    public static long number(JSONObject o,String key){return Math.max(0,o.optLong(key,0));}
    /**
     * Compact token count: K (thousand), M (million), E (亿 / 10^8), keeping two decimals under 10
     * and one decimal above, with trailing zeros stripped (650K rather than 650.0K).
     */
    public static String count(long value){
        if(value<1000)return Long.toString(Math.max(0,value));
        double scaled;String unit;
        if(value<1_000_000L){scaled=value/1_000d;unit="K";}
        else if(value<100_000_000L){scaled=value/1_000_000d;unit="M";}
        else{scaled=value/100_000_000d;unit="E";}
        String text=String.format(Locale.CHINA,scaled<10?"%.2f":"%.1f",scaled);
        while(text.endsWith("0"))text=text.substring(0,text.length()-1);
        if(text.endsWith("."))text=text.substring(0,text.length()-1);
        return text+unit;
    }
    public static String ratio(double value){return String.format(Locale.CHINA,value>0&&value<1?"%.2f%%":"%.1f%%",value);}
}
