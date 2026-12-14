package cn.qwenpaw.android;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strict release version parsed from a GitHub tag such as {@code v1.2.3}.
 *
 * <p>Version codes cannot use build time any more: the updater compares the installed package
 * against a value derived from the release tag on another machine. The mapping is
 * {@code 1_000_000 + major*10_000 + minor*100 + patch}; it is monotonic for two-digit components
 * and stays above the legacy debug timestamp range (100000..899999).
 */
final class UpdateVersion implements Comparable<UpdateVersion> {
    static final long CODE_BASE=1_000_000L;
    private static final Pattern TAG=Pattern.compile("^v(\\d{1,2})\\.(\\d{1,2})\\.(\\d{1,2})$");

    final int major,minor,patch;
    final long code;
    final String tag,name;

    private UpdateVersion(int major,int minor,int patch){
        this.major=major;this.minor=minor;this.patch=patch;
        this.code=code(major,minor,patch);
        this.name=major+"."+minor+"."+patch;
        this.tag="v"+name;
    }

    static UpdateVersion parseTag(String value){
        if(value==null)throw new IllegalArgumentException("版本号为空");
        Matcher matcher=TAG.matcher(value.trim());
        if(!matcher.matches())throw new IllegalArgumentException("版本 tag 必须是 vX.Y.Z");
        return new UpdateVersion(Integer.parseInt(matcher.group(1)),Integer.parseInt(matcher.group(2)),Integer.parseInt(matcher.group(3)));
    }

    static long code(int major,int minor,int patch){
        if(major<0||minor<0||patch<0||major>99||minor>99||patch>99)
            throw new IllegalArgumentException("版本号每一段必须在 0..99");
        return CODE_BASE+major*10_000L+minor*100L+patch;
    }

    @Override public int compareTo(UpdateVersion other){
        int compared=Integer.compare(major,other.major);
        if(compared!=0)return compared;
        compared=Integer.compare(minor,other.minor);
        return compared!=0?compared:Integer.compare(patch,other.patch);
    }

    @Override public boolean equals(Object other){
        return other instanceof UpdateVersion&&code==((UpdateVersion)other).code;
    }

    @Override public int hashCode(){return Long.hashCode(code);}

    @Override public String toString(){return name;}
}
