import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import dev.latvian.mods.rhino.ContextFactory;
import dev.latvian.mods.rhino.RhinoException;

/** Compiles KubeJS files with the Rhino JAR supplied on the Java classpath. */
class RhinoSyntaxCheck {
    public static void main(String[] args) {
        if (args.length == 0) {
            System.err.println("Usage: java --class-path <Rhino JAR> RhinoSyntaxCheck.java <script.js> [...]");
            System.exit(2);
        }

        var context = new ContextFactory().enter();
        int failures = 0;
        for (String arg : args) {
            var path = Path.of(arg);
            try {
                String source = Files.readString(path);
                if (source.startsWith("\uFEFF")) {
                    source = source.substring(1);
                }
                context.compileString(source, path.toString(), 1, null);
                System.out.println("Rhino parsed " + path);
            } catch (RhinoException | IOException error) {
                failures++;
                System.err.println(path + ": " + error.getMessage());
            }
        }
        if (failures > 0) {
            System.exit(1);
        }
    }
}
