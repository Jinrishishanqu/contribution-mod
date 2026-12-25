package cn.contribution.client;

import cn.contribution.shop.ShopOffer;

/** Local estimate for the current snapshot. The server still rechecks price and inventory. */
record ShopQuote(int quantity, long items, long total, long remaining, String error) {
    static ShopQuote estimate(ShopOffer offer, int balance, String text) {
        int quantity = 1;
        if (offer.cosmeticKey() == null) {
            try {
                quantity = Integer.parseInt(text);
            } catch (NumberFormatException invalid) {
                quantity = 0;
            }
        }
        if (quantity < 1 || quantity > 64) return new ShopQuote(0, 0, 0, balance, "份数限 1–64");
        long items = (long) offer.itemCount() * quantity, total = (long) offer.price() * quantity;
        long remaining = balance - total;
        String error =
                items > 2304
                        ? "最多 2304 个"
                        : total > Integer.MAX_VALUE
                                ? "总价超出上限"
                                : balance < 0
                                        ? "余额待刷新"
                                        : remaining < 0 ? "还差 " + (-remaining) + " 点" : "";
        return new ShopQuote(quantity, items, total, remaining, error);
    }

    boolean valid() {
        return error.isEmpty();
    }
}
