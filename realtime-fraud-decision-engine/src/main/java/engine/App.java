package engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import static engine.Policy.*;

@SpringBootApplication
public class App {
    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("replay")) Replay.main(new String[]{args[1]});
        else SpringApplication.run(App.class,args);
    }

    @Bean Ledger ledger(ObjectMapper json) throws Exception {
        return new Ledger(System.getenv().getOrDefault("LEDGER_PATH","engine.db"),json);
    }
}

@RestController
class Decisions {
    private final Ledger ledger;
    Decisions(Ledger ledger) { this.ledger = ledger; }

    @PostMapping("/decisions")
    Decision post(@RequestBody Event e) throws Exception { return ledger.score(e); }

    @GetMapping("/recent/{tenant}")
    java.util.List<Decision> recent(@PathVariable("tenant") String tenant) throws Exception {
        return ledger.recent(tenant);
    }

    @ExceptionHandler(Ledger.Conflict.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    String conflict() { return "ID already belongs to another payload"; }
}
