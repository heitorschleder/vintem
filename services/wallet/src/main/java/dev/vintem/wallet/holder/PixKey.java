package dev.vintem.wallet.holder;

import java.util.UUID;

public record PixKey(String key, String type, UUID holderId) {}
