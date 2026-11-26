package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.campus.trade.domain.Item;
import com.campus.trade.domain.ItemStatus;

/** 公开商品入口共用上架规则。卖家管理和审核队列有各自的身份检查。 */
public final class ItemVisibility {
    private ItemVisibility() {}

    public static boolean listed(Item item) {
        return item != null && item.getStatus() == ItemStatus.LISTED;
    }

    public static Item requireListed(Item item) {
        if (!listed(item)) throw BusinessError.missing("商品不存在或已下架");
        return item;
    }
}
