package com.lxq.common.core.event;

/** The user's profile changed. Consumers read the available fields in their own viewer context. */
public record UserProfileChangedEvent(Long userId)
{
}
