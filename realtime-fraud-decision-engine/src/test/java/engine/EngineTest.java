package engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static engine.Policy.*;

class EngineTest {
    Ledger db;
    @BeforeEach void init() throws Exception { db = new Ledger(":memory:", new ObjectMapper()); }
    @AfterEach void close() throws Exception { db.close(); }

    Event event(String tenant, int i, long time, String account) {
        return new Event(tenant,"tx"+i,time,Kind.PAYMENT,account,"shop",500,1000,"p");
    }

    @Test void duplicateOrConflict() throws Exception {
        var e = event("us",1,10,"A");
        assertEquals(db.score(e),db.score(e));
        assertThrows(Ledger.Conflict.class, () -> db.score(event("us",1,10,"B")));
        assertEquals(1,db.score(event("mx",1,10,"B")).recipientAttempts1h());
        assertEquals(1,db.recent("us").size());
    }

    @Test void phoneCountsDistinctAccounts() throws Exception {
        db.score(event("us",1,1,"A"));
        db.score(event("us",2,2,"A"));
        assertEquals(2,db.score(event("us",3,3,"B")).phoneAccounts30d());
        var shared = db.score(event("us",4,4,"C"));
        assertEquals("REVIEW",shared.action());
        assertEquals(3,shared.phoneAccounts30d());
        assertEquals(2,db.score(event("us",5,2592003,"D")).phoneAccounts30d());
    }

    @Test void burstAndExpiry() throws Exception {
        for(int i=1;i<=7;i++) db.score(event("us",i,1,"A"));
        assertTrue(db.score(event("us",8,3600,"A")).reasons().contains("RECIPIENT_BURST"));
        assertEquals(2,db.score(event("us",9,3601,"A")).recipientAttempts1h());
    }

    @Test void noFutureLeakage() throws Exception {
        db.score(event("us",1,30,"A"));
        var d = db.score(event("us",2,29,"B"));
        assertEquals(1,d.phoneAccounts30d());
        assertEquals(1,d.recipientAttempts1h());
    }

    @Test void highValueDrain() throws Exception {
        var d = db.score(new Event("us","id",1,Kind.CASH_OUT,"a","b",100000000,100000000,null));
        assertEquals("DECLINE",d.action());
        assertEquals(85,d.score());
        assertEquals(0,d.phoneAccounts30d());
    }

    @Test void zeroAmount() {
        assertEquals("ALLOW",decide(new Event("us","x",1,Kind.TRANSFER,"a","b",0,0,null),1,0).action());
    }

    @Test void invalidAmount() {
        assertThrows(IllegalArgumentException.class, () -> new Event("us","x",1,Kind.DEBIT,"a","b",-1,0,null));
    }
}
