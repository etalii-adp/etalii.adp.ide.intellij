package etalii.adp.fbl.support;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.TestAbortedException;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The ratchet of etalii.adp spec 108: the tests that do not pass yet, each listed in {@code fbl/testdata/pending.json}
 * with the FBL construct it waits on. A listed test that fails is reported as aborted, naming its construct; a listed
 * test that passes fails, so that its line is removed in the same change; a test that is not listed is judged as
 * always. So every change is green, every test is seen failing before it passes, and the list only shrinks.
 *
 * <p>A test's id is its class's simple name, {@code #}, its method's name and its arguments in parentheses, as
 * {@code ConformanceFixturesTest#theFixturePasses(conformance/fixtures/yaml-written-text)}. The extension is registered
 * for every test through {@code META-INF/services} and {@code junit-platform.properties}.
 */
public final class PendingTests implements InvocationInterceptor {

    /** The file, under {@code fbl/testdata}. */
    public static final String FILE = "pending.json";

    private static Map<String, Entry> pending;

    /** What a listed test waits on. */
    public record Entry(String construct, String fbl, String section) {
    }

    /** Every listed test by its id, read once. */
    public static synchronized Map<String, Entry> pending() {
        if (pending == null) {
            Map<String, Entry> read = new TreeMap<>();
            JsonObject root = JsonParser.parseString(new String(Corpus.bytes(FILE), UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> member : root.entrySet()) {
                JsonObject entry = member.getValue().getAsJsonObject();
                read.put(member.getKey(), new Entry(text(entry, "construct"), text(entry, "fbl"), text(entry, "section")));
            }
            pending = Collections.unmodifiableMap(read);
        }
        return pending;
    }

    /** The id of one invocation of a test method. */
    public static String id(Class<?> type, Method method, Object[] arguments) {
        return type.getSimpleName() + "#" + method.getName() + "("
                + Arrays.stream(arguments).map(String::valueOf).collect(Collectors.joining(", ")) + ")";
    }

    @Override
    public void interceptTestMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> invocationContext,
            ExtensionContext extensionContext) throws Throwable {
        judge(invocation, invocationContext);
    }

    @Override
    public void interceptTestTemplateMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> invocationContext,
            ExtensionContext extensionContext) throws Throwable {
        judge(invocation, invocationContext);
    }

    private static void judge(Invocation<Void> invocation, ReflectiveInvocationContext<Method> context) throws Throwable {
        String id = id(context.getTargetClass(), context.getExecutable(), context.getArguments().toArray());
        Entry entry = pending().get(id);
        if (entry == null) {
            try {
                invocation.proceed();
            } catch (TestAbortedException aborted) {
                throw aborted;
            } catch (Throwable failure) {
                record(id, failure);
                throw failure;
            }
            return;
        }
        try {
            invocation.proceed();
        } catch (TestAbortedException aborted) {
            throw aborted;
        } catch (Throwable failure) {
            TestAbortedException waiting = new TestAbortedException(
                    "Pending: waits on " + entry.construct() + " (FBL " + entry.fbl() + ", section " + entry.section() + ")");
            waiting.addSuppressed(failure);
            throw waiting;
        }
        throw new AssertionFailedError(id + " passes now; remove its line from fbl/testdata/" + FILE + ".");
    }

    /**
     * With the system property {@code adp.fbl.pending.record} naming a file, every failing test that is not listed is
     * appended to it, its id and its message on one line separated by a tab: what a newer corpus copy brings, for
     * {@code pending.json} (quickstart.md, "Taking a newer FBL later").
     */
    private static synchronized void record(String id, Throwable failure) {
        String file = System.getProperty("adp.fbl.pending.record");
        if (file == null || file.isBlank()) {
            return;
        }
        String message = String.valueOf(failure.getMessage()).replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
        try {
            java.nio.file.Files.writeString(java.nio.file.Path.of(file), id + "\t" + message + "\n", UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static String text(JsonObject entry, String name) {
        JsonElement value = entry.get(name);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }
}
