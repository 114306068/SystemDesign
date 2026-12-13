package tw.gigradar.dto;

import java.util.List;

/** 表演者／主辦方的公開個人頁。claimed 代表已有帳號認領、資料由本人維護。 */
public record PerformerProfileOut(PerformerOut performer, boolean claimed, long followerCount,
                                  List<EventOut> upcomingEvents, List<EventOut> pastEvents,
                                  List<ProductOut> products) {}
