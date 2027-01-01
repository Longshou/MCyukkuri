import io.github.longshou.mcyukkuri.pose.ChenTailTint;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Use the same tail shading as the client, without a wound overlay. */
final class PreviewTint {
    public static void main(String[] args) throws Exception {
        var in = new BufferedReader(new InputStreamReader(System.in));
        for (String part; (part = in.readLine()) != null;) {
            System.out.println(ChenTailTint.apply(part, 0xffffff));
        }
    }
}
