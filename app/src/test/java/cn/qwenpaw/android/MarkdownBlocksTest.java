package cn.qwenpaw.android;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class MarkdownBlocksTest {
    @Test public void tablesStayWhereTheyWereWritten(){
        String source="intro\n| a | b |\n|---|---|\n| 1 | 2 |\nafter";
        List<MarkdownBlocks.Block> blocks=MarkdownBlocks.split(source);
        assertEquals(3,blocks.size());
        assertEquals(MarkdownBlocks.Kind.PROSE,blocks.get(0).kind());
        assertTrue(blocks.get(0).text().contains("intro"));
        assertEquals(MarkdownBlocks.Kind.TABLE,blocks.get(1).kind());
        assertTrue(blocks.get(1).text().contains("| 1 | 2 |"));
        assertEquals(MarkdownBlocks.Kind.PROSE,blocks.get(2).kind());
        assertTrue(blocks.get(2).text().contains("after"));
    }
    @Test public void twoTablesKeepTheirRelativeOrder(){
        String source="a\n| h |\n|---|\n| 1 |\nb\n| h |\n|---|\n| 2 |\nc";
        List<MarkdownBlocks.Block> blocks=MarkdownBlocks.split(source);
        assertEquals("[PROSE, TABLE, PROSE, TABLE, PROSE]",blocks.stream().map(b->b.kind().name()).toList().toString());
    }
    @Test public void lonePipeLineStaysProse(){
        List<MarkdownBlocks.Block> blocks=MarkdownBlocks.split("hello\n| not a table |\nworld");
        assertEquals(1,blocks.size());
        assertEquals(MarkdownBlocks.Kind.PROSE,blocks.get(0).kind());
        assertTrue(blocks.get(0).text().contains("| not a table |"));
    }
    @Test public void pipesInsideFencesAreCodeNotTables(){
        List<MarkdownBlocks.Block> blocks=MarkdownBlocks.split("```\n| a | b |\n|---|---|\n```");
        assertEquals(1,blocks.size());
        assertEquals(MarkdownBlocks.Kind.CODE,blocks.get(0).kind());
    }
    @Test public void codeFencesBecomeBlocksInPlaceWithLanguage(){
        List<MarkdownBlocks.Block> blocks=MarkdownBlocks.split("before\n```kotlin\nval a = 1\n```\nafter");
        assertEquals("[PROSE, CODE, PROSE]",blocks.stream().map(b->b.kind().name()).toList().toString());
        assertEquals("kotlin",blocks.get(1).info());
        assertTrue(blocks.get(1).text().contains("val a = 1"));
    }
    @Test public void unclosedFenceStillBecomesCode(){
        List<MarkdownBlocks.Block> blocks=MarkdownBlocks.split("text\n```java\nint a;");
        assertEquals(MarkdownBlocks.Kind.CODE,blocks.get(1).kind());
        assertEquals("java",blocks.get(1).info());
    }
    @Test public void fenceBetweenTablesKeepsOrder(){
        String source="| a |\n|---|\n| 1 |\n```sh\necho hi\n```\n| b |\n|---|\n| 2 |";
        assertEquals("[TABLE, CODE, TABLE]",MarkdownBlocks.split(source).stream().map(b->b.kind().name()).toList().toString());
    }
    @Test public void tableAtTheEndIsNotLost(){
        List<MarkdownBlocks.Block> blocks=MarkdownBlocks.split("text\n| a |\n|---|");
        assertEquals(2,blocks.size());
        assertEquals(MarkdownBlocks.Kind.TABLE,blocks.get(1).kind());
    }
}
