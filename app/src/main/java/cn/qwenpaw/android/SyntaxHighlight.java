package cn.qwenpaw.android;

import java.util.*;

/**
 * Lightweight syntax colouring for the process detail sheet.
 *
 * <p>Deliberately not a highlighter library: the app only shows the command/output of a tool call,
 * so identifiers, line numbers and the full grammar do not matter. The pure-Java tokenizer returns
 * spans, which lets the JVM unit tests verify the ranges without touching android.text (the JVM
 * test classpath has no Robolectric).
 */
final class SyntaxHighlight {
    enum Kind { KEYWORD, STRING, COMMENT }

    static final class Span {
        final int start,end;final Kind kind;
        Span(int start,int end,Kind kind){this.start=start;this.end=end;this.kind=kind;}
        @Override public String toString(){return kind+":"+start+"-"+end;}
    }

    private static final Set<String> KEYWORDS=new HashSet<>(Arrays.asList(
        // shell
        "if","then","else","elif","fi","for","while","until","do","done","case","esac","in",
        "function","return","break","continue","export","local","readonly","set","unset","shift",
        "echo","printf","cd","pwd","test","exit","source","alias","eval","exec","trap",
        // powershell
        "param","begin","process","end","foreach","try","catch","finally","throw","switch",
        "elseif","function","filter","class","enum","using","return","break",
        // python
        "def","class","import","from","as","pass","raise","with","lambda","yield","assert","del",
        "global","nonlocal","and","or","not","is","print",
        // literals
        "True","False","None","true","false","null"));

    private SyntaxHighlight(){}

    /** Spans inside {@code code}; empty for very long text so a huge output never stalls the UI. */
    static List<Span> spans(String code){
        if(code==null||code.isEmpty()||code.length()>20000)return List.of();
        ArrayList<Span> out=new ArrayList<>();
        int i=0,n=code.length();
        while(i<n){
            char c=code.charAt(i);
            if(c=='\''||c=='"'){
                char quote=c;int start=i++;boolean triple=false;
                if(i+1<n&&code.charAt(i)==quote&&code.charAt(i+1)==quote){triple=true;i+=2;}
                while(i<n){
                    char d=code.charAt(i);
                    if(d=='\\'&&i+1<n){i+=2;continue;}
                    if(d==quote){
                        if(triple){if(i+2<n&&code.charAt(i+1)==quote&&code.charAt(i+2)==quote){i+=3;break;}i++;continue;}
                        i++;break;
                    }
                    i++;
                }
                out.add(new Span(start,i,Kind.STRING));continue;
            }
            if(c=='#'&&(i==0||code.charAt(i-1)=='\n'||Character.isWhitespace(code.charAt(i-1)))){
                int start=i;while(i<n&&code.charAt(i)!='\n')i++;
                out.add(new Span(start,i,Kind.COMMENT));continue;
            }
            if(c=='/'&&i+1<n&&code.charAt(i+1)=='/'){int start=i;while(i<n&&code.charAt(i)!='\n')i++;out.add(new Span(start,i,Kind.COMMENT));continue;}
            if(Character.isLetter(c)||c=='_'||c=='$'){
                int start=i++;
                while(i<n&&(Character.isLetterOrDigit(code.charAt(i))||code.charAt(i)=='_'||code.charAt(i)=='$'))i++;
                String word=code.substring(start,i);
                if(KEYWORDS.contains(word))out.add(new Span(start,i,Kind.KEYWORD));
                continue;
            }
            i++;
        }
        return out;
    }
}
