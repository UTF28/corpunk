package dev.utf28.corpunk.data.shape;

import com.google.gson.Gson;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.shape.ShapeDoc;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-reload scratch space handed to every {@link ShapeProvider}: the size limit to compile against,
 * a shared {@link Gson}, and somewhere to put what went wrong.
 *
 * <p>Issues accumulate here rather than as a return value so a provider can report a problem and
 * still hand back the shapes it did manage to build. {@link #drain()} is how the loader splits the
 * stream per provider, which is what makes an issue's {@code sourceId} useful in chat.
 *
 * <p>Not thread-safe by contract: one context belongs to one reload, built on the prepare thread.
 */
public final class LoadContext {

    private final int maxEdge;
    private final Gson gson;
    private final List<ValidationIssue> issues = new ArrayList<>();

    public LoadContext(int maxEdge, Gson gson) {
        this.maxEdge = maxEdge;
        this.gson = gson;
    }

    /** Per-side cell limit, normally {@link ShapeDoc#MAX_EDGE}. */
    public int maxEdge() {
        return maxEdge;
    }

    public Gson gson() {
        return gson;
    }

    public void report(ValidationIssue issue) {
        if (issue != null) issues.add(issue);
    }

    public void reportAll(List<ValidationIssue> collected) {
        if (collected != null) issues.addAll(collected);
    }

    public List<ValidationIssue> peek() {
        return List.copyOf(issues);
    }

    /** Take everything reported so far and reset, so the next provider starts clean. */
    public List<ValidationIssue> drain() {
        List<ValidationIssue> taken = new ArrayList<>(issues);
        issues.clear();
        return taken;
    }
}
