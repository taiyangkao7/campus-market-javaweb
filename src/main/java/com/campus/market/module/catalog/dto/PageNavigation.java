package com.campus.market.module.catalog.dto;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import com.campus.market.common.page.PageResult;

public record PageNavigation(String first, String previous, String next, String last, List<Link> links) {
    public record Link(int number, String url, boolean current) { }
    public static PageNavigation of(PageResult<?> page, IntFunction<String> url) {
        long lastPage = page.totalPages();
        int reachableLast = (int) Math.min(lastPage, Integer.MAX_VALUE);
        List<Link> links = new ArrayList<>();
        long start = Math.max(1L, Math.min((long) page.page() - 2, lastPage - 4));
        for (long n = start; n <= Math.min(lastPage, start + 4); n++) {
            if (n > Integer.MAX_VALUE) break;
            links.add(new Link((int) n, url.apply((int) n), n == page.page()));
        }
        return new PageNavigation(url.apply(1), page.hasPrevious() ? url.apply(page.page() - 1) : null,
                page.hasNext() ? url.apply(page.page() + 1) : null,
                reachableLast > 0 ? url.apply(reachableLast) : null, List.copyOf(links));
    }
}
