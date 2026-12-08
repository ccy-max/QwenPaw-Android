package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** The tool table mirrors the console's TOOL_PRESENTATION mapping. */
public class ToolPresentationTest {
    @Test public void knownToolsUseTheirConsoleGroup(){
        assertEquals(ToolPresentation.Group.RUNTIME,ToolPresentation.group("execute_shell_command"));
        assertEquals(ToolPresentation.Group.FILES,ToolPresentation.group("read_file"));
        assertEquals(ToolPresentation.Group.MEDIA,ToolPresentation.group("view_image"));
        assertEquals(ToolPresentation.Group.MEDIA,ToolPresentation.group("desktop_screenshot"));
        assertEquals(ToolPresentation.Group.WEB,ToolPresentation.group("web_search"));
        assertEquals(ToolPresentation.Group.AGENTS,ToolPresentation.group("spawn_subagent"));
    }

    @Test public void pluginToolsFallBackToNameHeuristics(){
        assertEquals(ToolPresentation.Group.RUNTIME,ToolPresentation.group("my_custom_shell"));
        assertEquals(ToolPresentation.Group.MEDIA,ToolPresentation.group("capture_image"));
        assertEquals(ToolPresentation.Group.OTHER,ToolPresentation.group("something_unknown"));
    }

    @Test public void mediaToolsGetDistinctGlyphs(){
        assertEquals("image",ToolPresentation.icon("view_image",ToolPresentation.Group.MEDIA));
        assertEquals("video",ToolPresentation.icon("view_video",ToolPresentation.Group.MEDIA));
        assertEquals("audio",ToolPresentation.icon("view_audio",ToolPresentation.Group.MEDIA));
        assertEquals("desktop",ToolPresentation.icon("desktop_screenshot",ToolPresentation.Group.MEDIA));
    }

    @Test public void writesUseTheAddFileGlyph(){
        assertEquals("filePlus",ToolPresentation.icon("write_file",ToolPresentation.Group.FILES));
        assertEquals("file",ToolPresentation.icon("read_file",ToolPresentation.Group.FILES));
    }
}
