package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Cron scheduling helpers: the parts of the page that can be wrong without a network. */
public class CronJobTest {

    @Test public void describesCommonSchedules() {
        assertEquals("每分钟", CronActivity.describe("*/1 * * * *"));
        assertEquals("每 15 分钟", CronActivity.describe("*/15 * * * *"));
        assertEquals("每小时第 30 分", CronActivity.describe("30 * * * *"));
        assertEquals("每天 09:05", CronActivity.describe("5 9 * * *"));
        assertEquals("每周一 09:00", CronActivity.describe("0 9 * * mon"));
        assertEquals("每周三 18:30", CronActivity.describe("30 18 * * wed"));
    }

    @Test public void leavesComplexSchedulesToTheRawExpression() {
        assertEquals("", CronActivity.describe("0 9 1 * *"));
        assertEquals("", CronActivity.describe("0 9 * 6 *"));
        assertEquals("", CronActivity.describe("not a cron"));
        assertEquals("", CronActivity.describe(null));
    }

    @Test public void statusLabelsAreLocalised() {
        assertEquals("成功", CronActivity.statusLabel("success"));
        assertEquals("失败", CronActivity.statusLabel("error"));
        assertEquals("执行中", CronActivity.statusLabel("running"));
        assertEquals("已跳过", CronActivity.statusLabel("skipped"));
        assertEquals("已取消", CronActivity.statusLabel("cancelled"));
        assertEquals("—", CronActivity.statusLabel(""));
        assertEquals("—", CronActivity.statusLabel(null));
    }

    @Test public void unreadableTimesFallBackToSomethingVisible() {
        assertEquals("—", CronActivity.when(""));
        assertEquals("—", CronActivity.when(null));
        assertEquals("不是时间", CronActivity.when("不是时间"));
    }
}
