package mlogcopilot.mlog;

import mlogcopilot.util.Hashing;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class MlogPatchTest{
    @Test
    void appliesOnlyAgainstTheOriginalHash(){
        String original = "set a 1\nprint a\nwait 1\n";
        MlogPatch patch = new MlogPatch("42", Hashing.sha256(original), 1, 2, "print a");
        assertEquals("set a 1\nprint a\nwait 1\n", patch.apply(original));
        assertThrows(IllegalStateException.class, () -> patch.apply("set a 2\nprint a\nwait 1\n"));
    }
}
