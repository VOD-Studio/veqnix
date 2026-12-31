package com.lxq.cloud.module.im.vo;

import lombok.Data;

/**
 * 用户资料卡片（点击聊天对方头像查看的基本信息）。
 *
 * @author lxq
 */
@Data
public class ImUserProfileVO
{
    private Long userId;

    private String userName;

    private String nickName;

    /** 查看者为该用户设置的私有备注；未设置时回退用户昵称。 */
    private String remark;

    /** 区分真实备注与昵称兜底，即使两者文字相同。 */
    private boolean customRemark;

    private String avatar;

    /** 性别（0男 1女 2未知，对应字典 sys_user.sex） */
    private String sex;

    private String email;

    private String phonenumber;

    private String deptName;

    /** IM 个人签名（23 号脚本；本人可在资料卡内修改） */
    private String signature;

    /** 拍一拍用语后缀（空=默认"拍了拍"话术；如"的肩膀"） */
    private String patSuffix;

    /** 跨站影子用户联邦地址（本地用户为 null） */
    private String federationId;

    private boolean online;

    private boolean away;

    private boolean bot;

    private Boolean qqBound = false;
}
