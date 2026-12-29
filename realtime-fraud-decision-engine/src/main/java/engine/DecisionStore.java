package engine;

import java.util.List;
import static engine.Policy.*;

interface DecisionStore extends AutoCloseable {
    Decision score(Event event) throws Exception;
    List<Decision> recent(String tenant) throws Exception;
}
