package filament.bridge;

import java.lang.instrument.*;

/** Started only by the isolated test profile. Never attaches to another process. */
public final class FilamentAgent {
    private static Instrumentation runtime;
    public static void premain(String args, Instrumentation inst) {
        if (inst.isRedefineClassesSupported()) runtime = inst;
    }
    public static boolean ready() { return runtime != null; }
    public static void apply(Class<?>[] classes, byte[][] bytes) throws Exception {
        var changes = new ClassDefinition[classes.length];
        for (int i=0; i<classes.length; i++) {
            String name = classes[i].getName();
            if (!name.matches("com\\.darkkyoung\\.(sayit|bountyhunter|beddefense)\\..+")
                    || name.contains(".mixin.") || !runtime.isModifiableClass(classes[i]))
                throw new UnsupportedOperationException(name);
            changes[i] = new ClassDefinition(classes[i], bytes[i]);
        }
        if(changes.length>0) runtime.redefineClasses(changes);
    }
}
