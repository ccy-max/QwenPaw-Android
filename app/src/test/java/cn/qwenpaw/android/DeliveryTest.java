package cn.qwenpaw.android;

import org.json.JSONArray;
import org.junit.Test;

import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class DeliveryTest {
    @Test public void newUserMessageStartsPending() {
        Transcript t = new Transcript();
        t.beginTurn();
        t.addUser("m1", Json.arr(Json.obj("type", "text", "text", "hi")));
        List<Transcript.Row> rows = t.rows();
        assertEquals(1, rows.size());
        assertEquals(Transcript.Delivery.PENDING, rows.get(0).delivery);
    }

    @Test public void confirmedReceiptClearsPendingState() {
        Transcript t = new Transcript();
        t.beginTurn();
        t.addUser("m1", Json.arr(Json.obj("type", "text", "text", "hi")));
        assertEquals(Transcript.Delivery.PENDING, t.delivery("m1"));
        t.markDelivery("m1", Transcript.Delivery.SENT);
        assertEquals(Transcript.Delivery.SENT, t.rows().get(0).delivery);
    }

    @Test public void failedDeliverySurvivesUntilRetried() {
        Transcript t = new Transcript();
        t.beginTurn();
        t.addUser("m1", Json.arr(Json.obj("type", "text", "text", "hi")));
        t.markDelivery("m1", Transcript.Delivery.FAILED);
        assertEquals(Transcript.Delivery.FAILED, t.rows().get(0).delivery);
        t.markDelivery("m1", Transcript.Delivery.PENDING);
        assertEquals(Transcript.Delivery.PENDING, t.rows().get(0).delivery);
    }

    @Test public void confirmDeliveryOnlyResolvesPendingIds() {
        Transcript t = new Transcript();
        t.beginTurn();
        t.addUser("m1", Json.arr(Json.obj("type", "text", "text", "a")));
        t.markDelivery("m1", Transcript.Delivery.FAILED);
        t.confirmDelivery(Set.of("m1"));
        assertEquals(Transcript.Delivery.FAILED, t.delivery("m1"));
    }

    @Test public void storedContentAllowsRetry() {
        Transcript t = new Transcript();
        JSONArray content = Json.arr(Json.obj("type", "text", "text", "retry me"));
        t.addUser("m1", content);
        assertEquals("retry me", Json.str(Json.object(t.userContent("m1").opt(0)), "text"));
        assertNull(t.userContent("missing"));
    }

    @Test public void historyResetClearsDeliveryState() {
        Transcript t = new Transcript();
        t.addUser("m1", Json.arr(Json.obj("type", "text", "text", "a")));
        t.clear();
        assertEquals(Transcript.Delivery.SENT, t.delivery("m1"));
    }
}
