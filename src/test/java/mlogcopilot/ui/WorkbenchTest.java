package mlogcopilot.ui;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkbenchTest{
    @Test void diffAlignsInsertionsInsteadOfChangingEverythingAfterwards(){
        assertEquals("--- current\n+++ proposed\n set x 0\n+print x\n end\n",
            DiffUtil.unified("set x 0\r\nend", "set x 0\nprint x\nend"));
        assertEquals("--- current\n+++ proposed\n+end\n", DiffUtil.unified("", "end"));
    }

    @Test void reflowUsesLogicalWidthAndHeight(){
        assertEquals(1, Workbench.layout(1280, 768));
        assertEquals(4, Workbench.layout(375, 800));
        assertEquals(2, Workbench.layout(720, 360));
        assertEquals(3, Workbench.layout(960, 400));
    }

    @Test void untrustedLabelsCannotSetSceneColors(){
        assertEquals("[[red]text[[]", Session.plain("[red]text[]"));
    }
}
