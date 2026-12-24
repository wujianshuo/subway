package cn.metro2.toilet.controller;

import cn.metro2.toilet.service.FeedbackService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

/** 乘客纠错提交入口。不需要登录，联系方式非必填。 */
@RestController
@RequestMapping("/api/v1")
public class FeedbackController {
    private final FeedbackService feedbackService;

    public FeedbackController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    @PostMapping("/feedback")
    public Map<String, Object> submit(@RequestBody FeedbackService.FeedbackRequest request,
                                      HttpServletRequest servletRequest) {
        return feedbackService.submit(request, servletRequest.getHeader("User-Agent"));
    }
}
