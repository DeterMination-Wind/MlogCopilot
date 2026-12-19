package mlogcopilot.mlog;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CliValidationTest{
    private final MlogValidator validator = new MlogValidator();

    @Test
    void preservesPositionsAcrossLabelsEscapesAndInlineStatements(){
        String code = "  start:; print \"hi\\\";#\"; wait 1 # end\r\njump start always 0 0";
        MlogLexer.Source scanned = MlogLexer.scan(code);
        assertEquals(3, scanned.instructionCount);
        assertEquals(1, scanned.labelCount);
        assertEquals(0, scanned.labels.get("start"));
        assertEquals(11, scanned.lines.get(1).column);
        assertEquals(2, scanned.lines.get(3).line);
        assertEquals("\"hi\\\";#\"", scanned.lines.get(1).tokens.get(1));
        assertFalse(validator.validate(code, false).hasErrors());
    }

    @Test
    void rejectsSilentTruncationAndEmptyPrograms(){
        String exact = "set a 1;".repeat(1000);
        assertFalse(validator.validate(exact, false).hasErrors());
        MlogValidationResult overflow = validator.validate(exact + "end", false);
        assertEquals(1001, overflow.instructionCount);
        assertTrue(overflow.hasErrors());
        StringBuilder labels = new StringBuilder();
        for(int i = 0; i < 501; i++) labels.append('l').append(i).append(":;");
        assertTrue(validator.validate(labels + "end", false).hasErrors());
        assertTrue(validator.validate("# comment\nloop:", false).hasErrors());
        assertTrue(validator.validate("print 1 #" + "汉".repeat(40000), false).hasErrors());
    }

    @Test
    void acceptsNoopAndPinpointsMalformedStatements(){
        assertFalse(validator.validateInGame("noop; drawflush display1", false, null).hasErrors());
        assertFalse(MlogKnowledgeBase.generate().privilegedInstructions.contains("drawflush"));
        MlogValidationResult bad = validator.validate("set a 1;   missing 2", false);
        assertTrue(bad.hasErrors());
        assertEquals(12, bad.diagnostics.get(0).column);
        assertEquals(1, bad.diagnostics.get(0).line);
        assertTrue(bad.diagnostics.get(0).message.contains("missing"));
    }

    @Test
    void evaluatesLinkUsesAndIgnoresUnrelatedVariables(){
        String code = "set tmp1 7; print tmp1; getlink cell1 0; read n cell1 2; drawflush screen; printflush message1; printflush message1";
        Map<String,String> actual = new HashMap<>();
        actual.put("screen", "memory-bank");
        actual.put("message1", "reinforced-message");
        var uses = LinkReport.inspect(MlogLexer.scan(code), actual);
        assertEquals(4, uses.size());
        assertEquals("runtime", uses.get(0).status);
        assertEquals("runtime", uses.get(1).status);
        assertEquals("conflict", uses.get(2).status);
        assertEquals("declared", uses.get(3).status);
        var validation = validator.validate(code, false, null, new HashSet<>());
        assertEquals(1, validation.warningCount());
        assertTrue(validation.diagnostics.get(0).message.contains("message1"));
    }
}
