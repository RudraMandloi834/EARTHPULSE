package com.earthpulse.api.common;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Standard structured paginated response envelope.
 */
public record PagedResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean isFirst,
        boolean isLast
) {
    public static <T> PagedResponse<T> from(Page<T> page) {
        return new PagedResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isFirst(),
                page.isLast()
        );
    }

    public static <T> PagedResponse<T> of(List<T> allItems, int page, int size) {
        if (allItems == null || allItems.isEmpty()) {
            return new PagedResponse<>(List.of(), Math.max(0, page), Math.max(1, size), 0, 0, true, true);
        }
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, size);
        int totalElements = allItems.size();
        int totalPages = (int) Math.ceil((double) totalElements / boundedSize);
        int fromIndex = Math.min(boundedPage * boundedSize, totalElements);
        int toIndex = Math.min(fromIndex + boundedSize, totalElements);
        List<T> subList = allItems.subList(fromIndex, toIndex);
        return new PagedResponse<>(
                subList,
                boundedPage,
                boundedSize,
                totalElements,
                totalPages,
                boundedPage == 0,
                boundedPage >= totalPages - 1 || totalPages == 0
        );
    }
}
