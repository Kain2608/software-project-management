package com.smartelectronicsupermarket.catalog.data;

import java.util.UUID;

public record CategoryRecord(UUID id, UUID parentId, String name) {
}
