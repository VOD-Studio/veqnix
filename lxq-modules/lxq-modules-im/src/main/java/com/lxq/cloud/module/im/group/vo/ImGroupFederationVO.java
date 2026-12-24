package com.lxq.cloud.module.im.group.vo;

/** 当前成员可见的群联邦设置。 */
public record ImGroupFederationVO(boolean available, String role, boolean archived, boolean canManage,
                                  String ownerDomain, String federationId, String myAddress, String kind)
{
}
