package com.finflow.ai.investigation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvestigationAnswerParserTest {

    private final InvestigationAnswerParser parser =
            new InvestigationAnswerParser(new ObjectMapper());

    @Test
    void parsesAValidJsonAnswer() {
        Optional<ParsedAnswer> answer = parser.parse("""
                {"summary":"The settled amount is 1.00 lower than recorded.",
                 "possibleCauses":["Gateway fee"],
                 "recommendedActions":["Compare the reports"]}
                """);

        assertTrue(answer.isPresent());
        assertEquals("The settled amount is 1.00 lower than recorded.", answer.get().summary());
        assertEquals(List.of("Gateway fee"), answer.get().possibleCauses());
        assertEquals(List.of("Compare the reports"), answer.get().recommendedActions());
    }

    @Test
    void extractsJsonFromProseAndCodeFences() {
        Optional<ParsedAnswer> answer = parser.parse("""
                Sure, here is the analysis:
                ```json
                {"summary":"No settlement line exists for this reference.","possibleCauses":["Not settled yet"],
                 "recommendedActions":["Check the next file"]}
                ```
                Let me know if you need more.
                """);

        assertTrue(answer.isPresent());
        assertEquals("No settlement line exists for this reference.", answer.get().summary());
    }

    @Test
    void rejectsAnswersThatDoNotMatchTheContract() {
        assertTrue(parser.parse(null).isEmpty());
        assertTrue(parser.parse("The gateway probably made a mistake.").isEmpty());
        assertTrue(parser.parse("{\"possibleCauses\":[\"A\"]}").isEmpty());
        assertTrue(parser.parse("{\"summary\":\"   \",\"possibleCauses\":[\"A\"]}").isEmpty());
        assertTrue(parser.parse("{\"summary\":\"A\",\"possibleCauses\":[],\"recommendedActions\":[]}").isEmpty());
        assertTrue(parser.parse("{\"summary\":\"A\",\"possibleCauses\":\"B\"}").isEmpty());
        assertTrue(parser.parse("[1,2,3]").isEmpty());
    }

    @Test
    void capsTheSizeOfTheAnswer() {
        String causes = IntStream.rangeClosed(1, 12)
                .mapToObj(number -> "\"cause " + number + "\"")
                .collect(Collectors.joining(","));
        String longItem = "x".repeat(400);

        Optional<ParsedAnswer> answer = parser.parse(
                "{\"summary\":\"A\",\"possibleCauses\":[" + causes + "],\"recommendedActions\":[\""
                        + longItem + "\"]}");

        assertTrue(answer.isPresent());
        assertEquals(8, answer.get().possibleCauses().size());
        assertEquals(300, answer.get().recommendedActions().get(0).length());
    }
}
