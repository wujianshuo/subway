package cn.metro2.toilet.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 统一错误返回。对外只给可读说明，堆栈只进日志。 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException exception) {
        HttpStatus status = HttpStatus.valueOf(exception.getStatus().value());
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("code", status.name());
        body.put("message", exception.getReason() == null ? status.getReasonPhrase() : exception.getReason());
        return ResponseEntity.status(status).body(body);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class, IllegalArgumentException.class})
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception exception) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("code", "BAD_REQUEST");
        if (exception instanceof MethodArgumentNotValidException) {
            List<String> messages = new ArrayList<String>();
            for (FieldError error : ((MethodArgumentNotValidException) exception).getBindingResult().getFieldErrors()) {
                messages.add(error.getField() + ": " + error.getDefaultMessage());
            }
            body.put("message", messages.isEmpty() ? "请求参数不正确" : String.join("；", messages));
        } else if (exception instanceof HttpMessageNotReadableException) {
            body.put("message", "请求体格式不正确");
        } else {
            body.put("message", exception.getMessage() == null ? "请求参数不正确" : exception.getMessage());
        }
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> handleTooLarge(MaxUploadSizeExceededException exception) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("code", "PAYLOAD_TOO_LARGE");
        body.put("message", "上传文件超过大小限制");
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleOther(Exception exception) {
        log.error("未预期的服务端异常", exception);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("code", "INTERNAL_ERROR");
        body.put("message", "服务暂时不可用，请稍后重试");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}
