import io.github.longshou.mcyukkuri.pose.IndividualLook;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Resolve the client's per-part palette for each look in the comparison sheet. */
final class PreviewTint {
    public static void main(String[] args) throws Exception {
        var in = new BufferedReader(new InputStreamReader(System.in));
        for (String part; (part = in.readLine()) != null;) {
            System.out.println(IndividualLook.ORIGINAL.tint(args[0], part) + " "
                    + IndividualLook.WARM.tint(args[0], part) + " "
                    + IndividualLook.COOL.tint(args[0], part));
        }
    }
}
