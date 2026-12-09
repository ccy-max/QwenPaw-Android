package cn.qwenpaw.android;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Checkpoint timeline labels, without reading a real graph. */
public class CheckpointsViewTest {

    @Test public void kindsAreLabelledInChinese() {
        assertEquals("自动", CheckpointsActivity.kindLabel("auto"));
        assertEquals("快照", CheckpointsActivity.kindLabel("snap"));
        assertEquals("回滚前", CheckpointsActivity.kindLabel("pre-restore"));
        assertEquals("其他", CheckpointsActivity.kindLabel("unknown"));
        assertEquals("其他", CheckpointsActivity.kindLabel(null));
    }

    @Test public void titlesFallBackFromSubjectToCommit() {
        assertEquals("整理了首页布局",
            CheckpointsActivity.nodeTitle(Json.obj("subject","整理了首页布局","query","q","name","n","commit","abcdef1234")));
        assertEquals("为什么按钮错位",
            CheckpointsActivity.nodeTitle(Json.obj("query","为什么按钮错位","name","n","commit","abcdef1234")));
        assertEquals("n", CheckpointsActivity.nodeTitle(Json.obj("name","n","commit","abcdef1234")));
        assertEquals("abcdef1", CheckpointsActivity.nodeTitle(Json.obj("commit","abcdef1234")));
        assertEquals("未命名检查点", CheckpointsActivity.nodeTitle(new JSONObject()));
        // Generated subjects must not leak into the title.
        assertEquals("QwenPaw项目拉取与迭代", CheckpointsActivity.nodeTitle(Json.obj(
            "subject","auto console-default-17966469-ca120b73","session_title","QwenPaw项目拉取与迭代")));
        assertEquals("n", CheckpointsActivity.nodeTitle(Json.obj("subject","1996756534132","name","n")));
    }

    @Test public void missingTimestampsDoNotRenderAsNumbers() {
        assertEquals("—", CheckpointsActivity.at(0));
        assertEquals("—", CheckpointsActivity.at(-1));
    }
}
