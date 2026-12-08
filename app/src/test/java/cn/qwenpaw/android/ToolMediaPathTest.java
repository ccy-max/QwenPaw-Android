package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** view_image and friends must expose the file they read, so the UI can show the picture. */
public class ToolMediaPathTest {
    private static Transcript.Row row(String name,String params){
        Transcript.Row r=new Transcript.Row("id","tool","assistant");
        r.title=name;r.params=params;r.done=true;
        return r;
    }

    @Test public void imagePathIsReadFromTheCallArguments(){
        Transcript.Row r=row("view_image","{\"image_path\":\"/tmp/shot.png\"}");
        assertEquals("/tmp/shot.png",ToolCardClassifier.field(r.params,"image_path","path","file_path"));
    }

    @Test public void desktopScreenshotFallsBackToPathKey(){
        Transcript.Row r=row("desktop_screenshot","{\"path\":\"/tmp/screen.png\"}");
        assertEquals("/tmp/screen.png",ToolCardClassifier.field(r.params,"image_path","path","file_path"));
    }

    @Test public void nonJsonArgumentsYieldNoPath(){
        Transcript.Row r=row("view_image","not json at all");
        assertEquals("",ToolCardClassifier.field(r.params,"image_path","path","file_path"));
    }
}
