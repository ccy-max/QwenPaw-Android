package cn.qwenpaw.android;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class SyntaxHighlightTest {
    private static String text(String code,SyntaxHighlight.Span span){return code.substring(span.start,span.end);}
    private static boolean has(String code,SyntaxHighlight.Kind kind,String word){
        for(SyntaxHighlight.Span span:SyntaxHighlight.spans(code))if(span.kind==kind&&text(code,span).equals(word))return true;
        return false;
    }
    @Test public void shellKeywordsAndStringsGetTheirOwnSpans(){
        String code="if [ \"$x\" = \"y\" ]; then echo ok; fi";
        assertTrue(has(code,SyntaxHighlight.Kind.KEYWORD,"if"));
        assertTrue(has(code,SyntaxHighlight.Kind.KEYWORD,"then"));
        assertTrue(has(code,SyntaxHighlight.Kind.KEYWORD,"echo"));
        assertTrue(has(code,SyntaxHighlight.Kind.STRING,"\"$x\""));
    }
    @Test public void pythonKeywordsAndCommentsAreFound(){
        String code="def f(x):\n    return True  # done";
        assertTrue(has(code,SyntaxHighlight.Kind.KEYWORD,"def"));
        assertTrue(has(code,SyntaxHighlight.Kind.KEYWORD,"return"));
        assertTrue(has(code,SyntaxHighlight.Kind.KEYWORD,"True"));
        assertTrue(has(code,SyntaxHighlight.Kind.COMMENT,"# done"));
    }
    @Test public void quotesInsideCommentsDoNotOpenAString(){
        String code="# don't parse this\necho ok";
        assertTrue(has(code,SyntaxHighlight.Kind.COMMENT,"# don't parse this"));
        assertTrue(has(code,SyntaxHighlight.Kind.KEYWORD,"echo"));
    }
    @Test public void hugeOutputIsLeftUncoloured(){
        String code="a".repeat(20001);
        assertTrue(SyntaxHighlight.spans(code).isEmpty());
    }
    @Test public void spansNeverOverlapOrExceedTheText(){
        String code="echo \"a b\" # note";
        List<SyntaxHighlight.Span> spans=SyntaxHighlight.spans(code);
        int last=0;
        for(SyntaxHighlight.Span span:spans){
            assertTrue(span.start>=last);assertTrue(span.end>span.start);assertTrue(span.end<=code.length());last=span.end;
        }
    }
}
