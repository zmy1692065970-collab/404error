package com.campus.trade.api;

import jakarta.validation.constraints.*;

public record ProfilePatch(
        @Size(min = 2, max = 16) String nickname,
        @Email @Size(max = 180) String email,
        @Pattern(regexp = "[+0-9() -]{0,24}") String phone,
        @Size(max = 100) String usualDeliveryPlace) {}
