import org.lwjgl.opengl.*;
import java.nio.file.*;
import java.util.*;

/** Compiles the tracer's compute shaders on this PC's OpenGL driver, off screen (a pbuffer, no window). */
public class GlCheck {
    static Path dir;
    static String includes(String src, Set<String> done) throws Exception {
        StringBuilder out = new StringBuilder();
        for (String line : src.split("\n", -1)) {
            String t = line.trim();
            if (t.startsWith("#include \"") && t.endsWith("\"")) {
                String f = t.substring(10, t.length() - 1);
                if (done.add(f)) out.append(includes(new String(Files.readAllBytes(dir.resolve(f)), "UTF-8"), done));
                out.append('\n');
            } else if (!t.startsWith("#extension GL_GOOGLE_include_directive")) out.append(line).append('\n');
        }
        return out.toString();
    }
    public static void main(String[] a) throws Exception {
        dir = Paths.get(a[0]);
        Pbuffer pb = new Pbuffer(16, 16, new PixelFormat(), null, null, new ContextAttribs(4, 3).withProfileCompatibility(true));
        pb.makeCurrent();
        System.out.println(GL11.glGetString(GL11.GL_RENDERER) + " | " + GL11.glGetString(GL11.GL_VERSION));
        int bad = 0;
        for (int i = 1; i < a.length; i++) {
            long t0 = System.nanoTime();
            String src = includes(new String(Files.readAllBytes(dir.resolve(a[i])), "UTF-8"), new HashSet<>());
            int sh = GL20.glCreateShader(GL43.GL_COMPUTE_SHADER);
            GL20.glShaderSource(sh, src);
            GL20.glCompileShader(sh);
            String res;
            if (GL20.glGetShaderi(sh, GL20.GL_COMPILE_STATUS) == 0) { res = "COMPILE FAIL\n" + GL20.glGetShaderInfoLog(sh, 4000); bad++; }
            else {
                int p = GL20.glCreateProgram();
                GL20.glAttachShader(p, sh);
                GL20.glLinkProgram(p);
                if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) {
                    String log = GL20.glGetProgramInfoLog(p, 100000);
                    int e = log.indexOf("-- error message --");
                    res = "LINK FAIL " + (e >= 0 ? log.substring(e, Math.min(log.length(), e + 120)).replace('\n', ' ') : log.substring(0, Math.min(400, log.length())));
                    bad++;
                } else res = "OK, binary " + GL20.glGetProgrami(p, GL41.GL_PROGRAM_BINARY_LENGTH) / 1024 + " KB";
            }
            System.out.printf("%-28s %s (%.1f s)%n", a[i], res, (System.nanoTime() - t0) / 1e9);
        }
        pb.destroy();
        System.exit(bad == 0 ? 0 : 1);
    }
}
