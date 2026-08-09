package mlogcopilot.llm;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class SseParserTest{
    @Test
    void parsesFragmentedMixedSseEvents(){
        List<String> events = new ArrayList<String>();
        List<String> data = new ArrayList<String>();
        SseParser parser = new SseParser((event, value) -> { events.add(event); data.add(value); });
        parser.feed("event: response.output_text.delta\r\ndata: {\"delta\":\"hel");
        parser.feed("lo\"}\n\nevent: response.completed\ndata: {}\n\n");
        parser.finish();
        assertEquals(2, events.size());
        assertEquals("response.output_text.delta", events.get(0));
        assertEquals("{\"delta\":\"hello\"}", data.get(0));
        assertEquals("response.completed", events.get(1));
    }

    @Test
    void joinsMultipleDataLines(){
        List<String> result = new ArrayList<String>();
        SseParser parser = new SseParser((event, data) -> result.add(data));
        parser.feed("data: one\ndata: two\n\n");
        assertEquals("one\ntwo", result.get(0));
    }
}
