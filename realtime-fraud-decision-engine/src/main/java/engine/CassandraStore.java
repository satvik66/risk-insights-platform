package engine;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.cql.*;
import com.datastax.oss.driver.api.core.uuid.Uuids;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.util.*;
import static engine.Policy.*;

/** Single writer per deployment. Keep the decision and its lookup rows in a logged batch. */
final class CassandraStore implements DecisionStore {
    private final CqlSession db;
    private final ObjectMapper json;
    private final PreparedStatement byId, writeId, range, writeSignal, latest, writeLatest;
    private static final long MONTH = 30L * 86400;

    CassandraStore(String host, ObjectMapper mapper) {
        json = mapper;
        db = CqlSession.builder().addContactPoint(new InetSocketAddress(host,9042))
            .withLocalDatacenter(System.getenv().getOrDefault("CASSANDRA_DC","datacenter1")).build();
        try {
            db.execute("CREATE KEYSPACE IF NOT EXISTS fraud_lab WITH replication = {'class':'NetworkTopologyStrategy','replication_factor':1}");
            db.execute("CREATE TABLE IF NOT EXISTS fraud_lab.decisions (tenant text,id text,payload text,decision text,PRIMARY KEY ((tenant,id)))");
            db.execute("""
                CREATE TABLE IF NOT EXISTS fraud_lab.signals (
                    tenant text, feature text, signal_key text, time_bucket bigint, ts bigint, id text, account text,
                    PRIMARY KEY ((tenant,feature,signal_key,time_bucket),ts,id))
                """);
            db.execute("""
                CREATE TABLE IF NOT EXISTS fraud_lab.recent (
                    tenant text, arrival timeuuid, decision text, PRIMARY KEY (tenant,arrival))
                    WITH CLUSTERING ORDER BY (arrival DESC) AND default_time_to_live=604800
                """);
            byId = db.prepare("SELECT payload,decision FROM fraud_lab.decisions WHERE tenant=? AND id=?");
            writeId = db.prepare("INSERT INTO fraud_lab.decisions (tenant,id,payload,decision) VALUES (?,?,?,?)");
            range = db.prepare("SELECT account FROM fraud_lab.signals WHERE tenant=? AND feature=? AND signal_key=? AND time_bucket=? AND ts>? AND ts<=?");
            writeSignal = db.prepare("INSERT INTO fraud_lab.signals (tenant,feature,signal_key,time_bucket,ts,id,account) VALUES (?,?,?,?,?,?,?)");
            latest = db.prepare("SELECT decision FROM fraud_lab.recent WHERE tenant=? LIMIT 20");
            writeLatest = db.prepare("INSERT INTO fraud_lab.recent (tenant,arrival,decision) VALUES (?,?,?)");
        } catch (RuntimeException ex) {
            db.close();
            throw ex;
        }
    }

    private int count(Event e, String feature, String signal_key, long window, BatchStatementBuilder batch) {
        if (signal_key == null) return 0;
        var accounts = new HashSet<String>();
        accounts.add(e.account());
        long end = e.timeSec(), start = end - window;
        int attempts = 1;
        for (long time_bucket = Math.max(0,start+1)/window; time_bucket <= end/window; time_bucket++) {
            for (Row row : db.execute(range.bind(e.tenant(),feature,signal_key,time_bucket,start,end))) {
                attempts++;
                if (feature.equals("phone")) accounts.add(row.getString("account"));
            }
        }
        batch.addStatement(writeSignal.bind(e.tenant(),feature,signal_key,end/window,end,e.id(),e.account()));
        return feature.equals("phone") ? accounts.size() : attempts;
    }

    public synchronized Decision score(Event e) throws Exception {
        String payload = json.writeValueAsString(e);
        Row old = db.execute(byId.bind(e.tenant(),e.id())).one();
        if (old != null) {
            if (!payload.equals(old.getString("payload"))) throw new Ledger.Conflict();
            return json.readValue(old.getString("decision"),Decision.class);
        }
        var batch = BatchStatement.builder(DefaultBatchType.LOGGED);
        int attempts = count(e,"recipient",e.recipient(),3600,batch);
        int accounts = count(e,"phone",e.phoneToken(),MONTH,batch);
        Decision d = decide(e,attempts,accounts);
        String result = json.writeValueAsString(d);
        batch.addStatement(writeId.bind(e.tenant(),e.id(),payload,result));
        batch.addStatement(writeLatest.bind(e.tenant(),Uuids.timeBased(),result));
        db.execute(batch.build());
        return d;
    }

    public List<Decision> recent(String tenant) throws Exception {
        var results = new ArrayList<Decision>();
        for (Row row : db.execute(latest.bind(tenant)))
            results.add(json.readValue(row.getString("decision"),Decision.class));
        return results;
    }
    public void close() { db.close(); }
}
