package com.finflow.ai.controller;

import com.finflow.ai.dto.QuestionRequest;
import com.finflow.ai.dto.QuestionResponse;
import com.finflow.ai.investigation.ExceptionQuestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ai/questions")
@Tag(name = "AI portfolio questions", description = "Verified aggregate answers. No model-generated numbers.")
public class QuestionController {

    private final ExceptionQuestionService service;

    public QuestionController(ExceptionQuestionService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Ask an aggregate exception question",
            description = "Answers portfolio questions such as high-priority open work, the category that "
                    + "increased this week and historical category counts. Every number comes from the "
                    + "Reconciliation Service; the model is not used for arithmetic.")
    public QuestionResponse ask(@Valid @RequestBody QuestionRequest request) {
        return service.answer(request.question(), request.days());
    }
}
