package com.campus.market;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.page.PageResult;
import static org.assertj.core.api.Assertions.*;

class PageContractTest {
    @Test
    void defaultsAndLargeOffsetsAreSafe() {
        assertThat(PageRequest.of(null, null)).isEqualTo(new PageRequest(1, 12));
        assertThat(new PageRequest(Integer.MAX_VALUE, 100).offset()).isEqualTo(214748364600L);
    }

    @Test
    void invalidPagingCannotReachSql() {
        assertThatThrownBy(() -> new PageRequest(0, 12)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> new PageRequest(1, 0)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> new PageRequest(1, 101)).isInstanceOf(BusinessException.class);
    }

    @Test
    void emptyAndPartialLastPagesHaveCorrectNavigation() {
        PageResult<String> empty = PageResult.of(List.of(), 0, new PageRequest(1, 12));
        assertThat(empty.totalPages()).isZero();
        assertThat(empty.hasNext()).isFalse();
        assertThat(empty.hasPrevious()).isFalse();
        var items = new ArrayList<>(List.of("last"));
        PageResult<String> last = PageResult.of(items, 13, new PageRequest(2, 12));
        items.clear();
        assertThat(last.items()).containsExactly("last");
        assertThat(last.totalPages()).isEqualTo(2);
        assertThat(last.hasNext()).isFalse();
        assertThat(last.hasPrevious()).isTrue();
    }
}
