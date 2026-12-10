package cn.qwenpaw.android;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class SlashCommandsTest {
    private static CommandCatalog.Entry entry(String command,String title,String description){
        return new CommandCatalog.Entry(command,title,description,"常用");
    }
    private static final List<CommandCatalog.Entry> ALL=List.of(
        entry("/compact","压缩上下文","整理当前上下文，保留继续对话所需的信息"),
        entry("/new","开始新上下文","按服务端配置保存记忆"),
        entry("/clear","清空上下文","重置当前上下文"),
        entry("/skills","查看技能","让智能体列出当前可用技能"),
        entry("/make-skill","make-skill","把流程保存为技能"));

    @Test public void queryOnlyAppliesToLeadingToken(){
        assertEquals("",SlashCommands.query("/"));
        assertEquals("ski",SlashCommands.query("/ski"));
        assertNull("a space means the token is complete",SlashCommands.query("/skills "));
        assertNull(SlashCommands.query("hello /sk"));
        assertNull(SlashCommands.query(""));
    }

    @Test public void emptyQueryListsBuiltInsInConsoleOrder(){
        List<CommandCatalog.Entry> shown=SlashCommands.filter(ALL,"");
        assertEquals("/new",shown.get(0).command());
        assertEquals("/clear",shown.get(1).command());
        assertEquals("/compact",shown.get(2).command());
        assertEquals("/skills",shown.get(3).command());
        assertEquals(5,shown.size());
    }

    @Test public void prefixMatchesComeBeforeSubstringMatches(){
        List<CommandCatalog.Entry> shown=SlashCommands.filter(ALL,"ski");
        assertFalse(shown.isEmpty());
        assertEquals("/skills",shown.get(0).command());
        assertTrue("substring hit keeps /make-skill reachable",shown.stream().anyMatch(e->e.command().equals("/make-skill")));
    }

    @Test public void chineseDescriptionMatchesToo(){
        List<CommandCatalog.Entry> shown=SlashCommands.filter(ALL,"压缩");
        assertEquals(1,shown.size());
        assertEquals("/compact",shown.get(0).command());
    }
}
