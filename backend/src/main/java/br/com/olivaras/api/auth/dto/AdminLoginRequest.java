package br.com.olivaras.api.auth.dto;

import br.com.olivaras.api.auth.validation.BcryptPasswordLength;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminLoginRequest(
        @NotBlank @Size(max = 254) String username,
        @NotBlank @BcryptPasswordLength String password) {}
