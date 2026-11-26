package com.campus.trade.domain;

/**
 * 账号角色，决定接口访问权限。
 * STUDENT=普通学生（买卖双方）；ADMIN=平台管理员；AUDITOR=审核员（只处理商品审核与举报）。
 */
public enum Role
{
    STUDENT, ADMIN, AUDITOR
}