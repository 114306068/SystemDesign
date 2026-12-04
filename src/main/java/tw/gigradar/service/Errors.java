package tw.gigradar.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** API 錯誤的簡寫。丟出後由 ApiExceptionHandler 轉成 {"detail": "..."}。 */
public final class Errors {

    private Errors() {}

    /** 400 輸入資料不合理 */
    public static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    /** 403 有登入但沒有權限 */
    public static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }

    /** 404 找不到（別人的資料也回 404，不透露它存在） */
    public static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    /** 409 狀態衝突（重複、已被處理過） */
    public static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
