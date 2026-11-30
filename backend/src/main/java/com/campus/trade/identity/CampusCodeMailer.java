package com.campus.trade.identity;

import static com.campus.trade.api.BusinessError.external;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class CampusCodeMailer {
    private final ObjectProvider<JavaMailSender> sender;
    private final String host;
    private final String from;

    public CampusCodeMailer(ObjectProvider<JavaMailSender> sender,
            @Value("${spring.mail.host:}") String host,
            @Value("${app.identity.mail-from:}") String from) {
        this.sender = sender;
        this.host = host;
        this.from = from;
    }

    public void deliver(String email, String code) {
        JavaMailSender mail = sender.getIfAvailable();
        if (mail == null || host.isBlank() || from.isBlank()) throw external("校园邮件服务尚未配置");
        var message = new SimpleMailMessage();
        message.setTo(email);
        message.setFrom(from);
        message.setSubject("校园身份认证验证码");
        message.setText("本次校园身份认证验证码为 " + code + "，十分钟内有效。请勿转发。");
        try {
            mail.send(message);
        } catch (MailException e) {
            throw external("校园邮件暂时无法投递，请稍后重试");
        }
    }
}
