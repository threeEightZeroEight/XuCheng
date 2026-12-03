package com.xucheng.api.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record CreateBatchRequest(String name, @NotEmpty(message = "documentIds must not be empty") List<String> documentIds) {
}