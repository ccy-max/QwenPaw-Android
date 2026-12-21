package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.*;

/** Table row parsing shared by chat bubbles and the full-page document viewer. */
public class TableCellsTest {
    @Test public void splitsPaddedCells(){
        assertArrayEquals(new String[]{"项","值"},MessageAdapter.tableCells("| 项 | 值 |"));
    }
    @Test public void keepsEmptyCells(){
        String[] cells=MessageAdapter.tableCells("| a || c |");
        assertEquals(3,cells.length);
        assertEquals("",cells[1]);
        assertEquals("c",cells[2]);
    }
    @Test public void ignoresNonTableLines(){
        assertEquals(0,MessageAdapter.tableCells("plain text").length);
        assertEquals(0,MessageAdapter.tableCells("|").length);
    }
    @Test public void recognizesSeparatorRow(){
        assertTrue(MessageAdapter.isTableSeparator(new String[]{"---",":---:","---:"}));
        assertFalse(MessageAdapter.isTableSeparator(new String[]{"项","值"}));
    }
    @Test public void tableWithWrappedCellsStaysSingleTableBlock(){
        String source="intro\n| 版本 | 主题 |\n|---|---|\n| v0.1.x | 首版：OFV 替换 |\n| v0.2.x | 场景方案级接管 |";
        var blocks=MarkdownBlocks.split(source);
        assertEquals("[PROSE, TABLE]",blocks.stream().map(b->b.kind().name()).toList().toString());
        String[] lines=blocks.get(1).text().split("\n");
        assertArrayEquals(new String[]{"版本","主题"},MessageAdapter.tableCells(lines[0]));
        assertTrue(MessageAdapter.isTableSeparator(MessageAdapter.tableCells(lines[1])));
        assertEquals("首版：OFV 替换",MessageAdapter.tableCells(lines[2])[1]);
    }
}
