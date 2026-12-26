package com.wdenberg.task.dto;

import com.wdenberg.task.domain.model.TaskPriority;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record TaskCreteRequest(

        @NotBlank(message = "O Titulo é Obrigatorio")
        @Size(min = 3, max = 100, message = "O Titulo deve ter entre 3 e 100 Caracteres.")
        String title,

        @Size(max = 500, message = "A descrição não pode exceder mais de 500 caracteres")
        String description,
        TaskPriority priority,

        @FutureOrPresent(message = "A Data de conclusão deve ser no presente ou no futuro")
        Instant dueDate
) {

        // Construtor secundário para manter compatibilidade com 3 parâmetros
        public TaskCreteRequest(String title, String description, Instant dueDate) {
                this(title, description, TaskPriority.MEDIUM, dueDate);
        }
}
