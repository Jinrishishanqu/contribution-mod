package cn.contribution.ui;

import cn.contribution.telemetry.Telemetry;

import java.util.UUID;

/**
 * The only page labels allowed into UI events. Never use a title, payload or untrusted view
 * directly.
 */
public enum UiPage {
    HOME("contribution", "home"),
    PROFILE("contribution", "profile"),
    INDUSTRIES("contribution", "industries"),
    CHECKIN("contribution", "checkin"),
    HISTORY("contribution", "history"),
    RANKING("contribution", "ranking"),
    RANKING_MENU("contribution", "ranking_menu"),
    ACCOUNTS("contribution", "accounts"),
    MESSAGE("contribution", "message"),
    MARKET("stock", "market"),
    PORTFOLIO("stock", "portfolio"),
    DETAIL("stock", "detail"),
    SORT("stock", "sort"),
    CHART("stock", "chart"),
    METRICS("stock", "metrics"),
    REVIEW("stock", "review"),
    RECEIPT("stock", "receipt"),
    SECTORS("stock", "sectors"),
    RULES("stock", "rules"),
    STOCK_MESSAGE("stock", "message"),
    CATALOG("shop", "catalog"),
    SHOP_ADMIN("shop", "admin"),
    EDITOR("shop", "editor"),
    PREVIEW("shop", "preview"),
    NOTICE("shop", "notice"),
    SHOWCASE("shop", "showcase"),
    SKINS("skin", "catalog"),
    SKIN_PREVIEW("skin", "preview");

    public final String surface;
    public final String page;

    UiPage(String surface, String page) {
        this.surface = surface;
        this.page = page;
    }

    public static UiPage contribution(String view) {
        if (view == null) return MESSAGE;
        return switch (view) {
            case "home" -> HOME;
            case "profile", "account", "stats" -> PROFILE;
            case "industries" -> INDUSTRIES;
            case "checkin" -> CHECKIN;
            case "history" -> HISTORY;
            case "ranking", "leaderboards" -> RANKING;
            case "leaderboard_industries" -> RANKING_MENU;
            case "admin", "admin_search", "accounts" -> ACCOUNTS;
            default -> MESSAGE;
        };
    }

    public static UiPage stock(String view) {
        if (view == null) return null;
        return switch (view) {
            case "market" -> MARKET;
            case "profile" -> PORTFOLIO;
            case "detail" -> DETAIL;
            case "receipt" -> RECEIPT;
            default -> null;
        };
    }

    public static UiPage shop(String view) {
        if (view == null) return NOTICE;
        return switch (view) {
            case "catalog", "catalog_refresh", "catalog_return" -> CATALOG;
            case "admin" -> SHOP_ADMIN;
            case "edit", "create" -> EDITOR;
            default -> NOTICE;
        };
    }

    public void sent(UUID player, boolean dedicatedUi) {
        if (!Telemetry.enabled()) return;
        Telemetry.event(
                "ui_present",
                player,
                "surface",
                surface,
                "page",
                page,
                "mode",
                dedicatedUi ? "client" : "vanilla");
    }
}
