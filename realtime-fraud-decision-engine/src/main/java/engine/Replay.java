package engine;

import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import static engine.Policy.*;

public class Replay {
    private static long cents(String s) {
        return new BigDecimal(s).movePointRight(2).longValueExact();
    }

    // PaySim has only hourly timestamps. The open lower bound removes all earlier hours.
    public static void main(String[] args) throws Exception {
        int hour = 0;
        var recipients = new HashMap<String,Integer>();
        long n = 0, drainAlerts = 0, drainHits = 0;
        long[][] counts = new long[3][2];
        try (var in = Files.newBufferedReader(Path.of(args[0]))) {
            if (!"step,type,amount,nameOrig,oldbalanceOrg,newbalanceOrig,nameDest,oldbalanceDest,newbalanceDest,isFraud,isFlaggedFraud".equals(in.readLine()))
                throw new IllegalArgumentException("Unexpected PaySim header");
            for (String line; (line = in.readLine()) != null;) {
                var f = line.split(",", -1);
                int step = Integer.parseInt(f[0]);
                if (step < hour || f.length != 11) throw new IllegalArgumentException("Invalid row " + (n+1));
                if (step != hour) {
                    recipients.clear();
                    hour = step;
                }
                var e = new Event("demo", Long.toString(++n), step * 3600L, Kind.valueOf(f[1]),
                        f[3], f[6], cents(f[2]), cents(f[4]), null);
                var d = decide(e, recipients.merge(e.recipient(), 1, Integer::sum), 0);
                int bucket = switch (d.action()) {
                    case "ALLOW" -> 0;
                    case "REVIEW" -> 1;
                    default -> 2;
                };
                int label = Integer.parseInt(f[9]);
                if (d.reasons().contains("FULL_BALANCE")) {
                    drainAlerts++;
                    drainHits += label;
                }
                counts[bucket][label]++;
            }
        }
        long tp = counts[1][1]+counts[2][1], fp = counts[1][0]+counts[2][0];
        System.out.println("action,legitimate,fraud");
        int i = 0;
        for (String action : List.of("ALLOW","REVIEW","DECLINE")) {
            System.out.println(action + "," + counts[i][0] + "," + counts[i][1]);
            i++;
        }
        System.err.printf("Full balance alone: %d alerts, %d true positives%n",drainAlerts,drainHits);
        System.err.printf(Locale.ROOT, "%d rows, precision %.4f%%, recall %.4f%%%n",
                n, 100.0*tp/(tp+fp), 100.0*tp/(tp+counts[0][1]));
    }
}
