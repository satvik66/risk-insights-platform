package engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.*;
import java.util.*;
import static engine.Policy.*;

/** One serialized writer for REST and Kafka. A retry always sees the original decision. */
public final class Ledger implements DecisionStore {
    private final Connection db;
    private final ObjectMapper json;

    public Ledger(String path, ObjectMapper json) throws SQLException {
        this.json = json;
        db = DriverManager.getConnection("jdbc:sqlite:" + path);
        try (var s = db.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("""
                CREATE TABLE IF NOT EXISTS events(
                  tenant TEXT, id TEXT, ts INTEGER, account TEXT, recipient TEXT, phone TEXT,
                  payload TEXT, decision TEXT, PRIMARY KEY(tenant,id))
                """);
            s.execute("CREATE INDEX IF NOT EXISTS burst ON events(tenant,recipient,ts)");
            s.execute("CREATE INDEX IF NOT EXISTS reuse ON events(tenant,phone,ts,account)");
        }
        db.setAutoCommit(false);
    }

    private PreparedStatement query(String sql, Object... values) throws SQLException {
        var q = db.prepareStatement(sql);
        for (int i=0; i<values.length; i++) q.setObject(i+1,values[i]);
        return q;
    }

    private int count(String sql, Object... args) throws SQLException {
        try (var q = query(sql,args); var rows = q.executeQuery()) {
            rows.next();
            return rows.getInt(1);
        }
    }

    public static class Conflict extends RuntimeException {}

    public synchronized Decision score(Event e) throws Exception {
        try {
            Decision result = apply(e);
            db.commit();
            return result;
        } catch (Exception ex) {
            db.rollback();
            throw ex;
        }
    }

    private Decision apply(Event e) throws Exception {
        String payload = json.writeValueAsString(e);
        try (var q = query("SELECT payload,decision FROM events WHERE tenant=? AND id=?",e.tenant(),e.id());
             var rows = q.executeQuery()) {
            if (rows.next()) {
                if (!payload.equals(rows.getString(1))) throw new Conflict();
                return json.readValue(rows.getString(2),Decision.class);
            }
        }
        int attempts = 1 + count("SELECT count(*) FROM events WHERE tenant=? AND recipient=? AND ts>? AND ts<=?",
                e.tenant(),e.recipient(),e.timeSec()-3600,e.timeSec());
        int accounts = e.phoneToken()==null ? 0 : 1 + count("""
                SELECT count(DISTINCT account) FROM events
                WHERE tenant=? AND phone=? AND ts>? AND ts<=? AND account<>?
                """,e.tenant(),e.phoneToken(),e.timeSec()-30L*86400,e.timeSec(),e.account());
        Decision d = decide(e,attempts,accounts);
        try (var q = query("INSERT INTO events VALUES(?,?,?,?,?,?,?,?)",e.tenant(),e.id(),e.timeSec(),
                e.account(),e.recipient(),e.phoneToken(),payload,json.writeValueAsString(d))) {
            q.executeUpdate();
        }
        return d;
    }

    public synchronized List<Decision> recent(String tenant) throws Exception {
        var list = new ArrayList<Decision>();
        try (var q = query("SELECT decision FROM events WHERE tenant=? ORDER BY rowid DESC LIMIT 20",tenant);
             var rows = q.executeQuery()) {
            while (rows.next()) list.add(json.readValue(rows.getString(1),Decision.class));
        } finally {
            db.rollback();
        }
        return list;
    }

    public void close() throws SQLException { db.close(); }
}
