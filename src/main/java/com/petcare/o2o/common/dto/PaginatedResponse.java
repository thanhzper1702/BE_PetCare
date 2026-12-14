package com.petcare.o2o.common.dto;

import java.util.List;

public record PaginatedResponse<T>(
    List<T> items,
    long total,
    int page,
    int pageSize,
    int totalPages
) {}
