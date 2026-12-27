package smoke;

import java.lang.instrument.ClassDefinition;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;

/** Development entry point for one disposable JVM, using Java's standard HotSwap API. */
public final class LabHotSwap {
    private LabHotSwap() {}

    public static void premain(String args, Instrumentation inst) throws Exception {
        if (!inst.isRedefineClassesSupported())
            throw new IllegalStateException("HotSwap unavailable");
        Path work = Path.of("..").toRealPath();
        if (!work.getFileName().toString().startsWith("live-")
                || !work.getParent().getFileName().toString().equals("raid-lab")
                || !Files.isRegularFile(work.resolve("release.jar")))
            throw new IllegalStateException("Not a local development instance");
        var worker = new Thread(() -> watch(work, inst), "lab-class-reload");
        worker.setDaemon(true);
        worker.start();
    }

    private static void watch(Path work, Instrumentation inst) {
        Path request = Path.of("reload.list"), reply = Path.of("reload.done");
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(125);
                if (!Files.isRegularFile(request) || Files.exists(reply)) continue;
                String result;
                try {
                    var names = new HashSet<>(Files.readAllLines(request));
                    var definitions = new ArrayList<ClassDefinition>();
                    var root = work.resolve("classes-live").toRealPath();
                    for (var loaded : inst.getAllLoadedClasses()) {
                        String name = loaded.getName();
                        if (!names.contains(name)) continue;
                        if (!name.startsWith("cn.contribution.")
                                || name.startsWith("cn.contribution.mixin.")
                                || !inst.isModifiableClass(loaded))
                            throw new IllegalArgumentException("Not hot-swappable: " + name);
                        var path = root.resolve(name.replace('.', '/') + ".class").toRealPath();
                        if (!path.startsWith(root))
                            throw new IllegalArgumentException("Invalid class path");
                        definitions.add(new ClassDefinition(loaded, Files.readAllBytes(path)));
                    }
                    if (!definitions.isEmpty())
                        inst.redefineClasses(definitions.toArray(ClassDefinition[]::new));
                    result =
                            "OK "
                                    + definitions.size()
                                    + " "
                                    + String.join(
                                            " ",
                                            definitions.stream()
                                                    .map(c -> c.getDefinitionClass().getName())
                                                    .sorted()
                                                    .toList());
                } catch (Exception | LinkageError ex) {
                    result = "RESTART " + ex;
                }
                Files.delete(request);
                Path tmp = Path.of("reload.tmp");
                Files.writeString(tmp, result);
                Files.move(tmp, reply);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
