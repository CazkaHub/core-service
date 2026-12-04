package com.cazka.core.config;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class JwtPrincipal {

    private final UUID userId;
    private final String username;
    private final String role;
}
