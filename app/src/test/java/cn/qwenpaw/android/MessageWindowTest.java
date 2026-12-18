package cn.qwenpaw.android;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class MessageWindowTest {
    private static List<Transcript.Row> rows(String prefix,int count){
        List<Transcript.Row> list=new ArrayList<>();
        for(int i=0;i<count;i++){
            Transcript.Row row=new Transcript.Row(prefix+i,"text","assistant");
            list.add(row);
        }
        return list;
    }

    @Test public void opensOnTheLastPage() {
        assertEquals(20,MessageAdapter.resolveStart(rows("r",100),0,"",true,false));
    }

    @Test public void followingTheTailKeepsTheNewestWindowAfterOlderPagesPrepend() {
        // Preloading older pages must actually expose their rows instead of pinning the old first row.
        assertEquals(120,MessageAdapter.resolveStart(rows("r",200),150,"r150",true,false));
    }

    @Test public void keepsTheFirstVisibleRowWhenHistoryArrivesAbove() {
        List<Transcript.Row> all=rows("r",200);
        assertEquals(150,MessageAdapter.resolveStart(all,150,"r150",false,false));
    }

    @Test public void keepsTheFirstVisibleRowWhenRowsAreRemovedAbove() {
        List<Transcript.Row> all=rows("r",100);
        // The window used to start at r50, now it is the 41st row after 10 earlier rows vanished.
        all=all.subList(10,100);
        assertEquals(40,MessageAdapter.resolveStart(all,50,"r50",false,false));
    }

    @Test public void fallsBackToTheOldIndexWhenTheAnchorIsGone() {
        assertEquals(20,MessageAdapter.resolveStart(rows("r",100),50,"missing",false,false));
    }

    @Test public void keepsAnExplicitlyExpandedStart() {
        assertEquals(35,MessageAdapter.resolveStart(rows("r",100),35,"",false,true));
    }

    @Test public void ignoresTheTailSpacerAsAnchor() {
        List<Transcript.Row> all=rows("r",100);
        all.add(new Transcript.Row("list:tail","tail","system"));
        assertEquals(21,MessageAdapter.resolveStart(all,99,"list:tail",false,false));
    }
}
