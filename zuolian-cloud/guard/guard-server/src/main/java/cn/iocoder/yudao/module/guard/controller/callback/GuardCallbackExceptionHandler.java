package cn.iocoder.yudao.module.guard.controller.callback;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes=GuardReportCallbackController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GuardCallbackExceptionHandler {
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class, IllegalArgumentException.class})
    public ResponseEntity<GuardReportCallbackController.Ack> invalid(Exception ignored) {
        return ResponseEntity.badRequest().body(new GuardReportCallbackController.Ack("400", false, "回调参数错误"));
    }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<GuardReportCallbackController.Ack> failed(Exception ignored) {
        return ResponseEntity.status(503).body(new GuardReportCallbackController.Ack("503", false, "回调暂未接收成功，请稍后重试"));
    }
}
