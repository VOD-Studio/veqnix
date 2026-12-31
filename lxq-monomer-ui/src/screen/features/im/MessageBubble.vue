<template>
  <article
    ref="rootEl"
    class="message-row"
    :class="{ 'is-mine': mine, 'is-revoked': isRevoked, 'is-bot': isBotMessage }"
    :aria-busy="message.draft ? true : undefined"
    :data-chat-row="rowKey || undefined"
    :data-animate-in="animateIn && !isPatRow && !isRevoked && !isGroupNotice ? '' : undefined"
    :data-msg-id="message.msgId || null"
    :data-msg-ids="stackItems ? stackItems.map((item) => item.message.msgId).filter(Boolean).join(' ') : null"
    @click.capture="guardPressClick"
    @preview-card="syncPreviewCard($event.detail)"
           @reveal-stack-item="revealStackItem($event.detail)"
    @reveal-gallery-item="revealGalleryItem($event.detail)"
    @contextmenu="onContextmenu"
    @pointerdown="onPointerdown"
    @pointermove="onPointermove"
    @pointerup="cancelPress"
    @pointercancel="cancelPress">
    <time v-if="showTime" class="message-row__time">{{ formattedTime }}</time>
    <p v-if="isPatRow || isRevoked || isGroupNotice" class="message-row__revoked"
       :class="{ 'message-row__pat': isPatRow, 'message-row__notice': isGroupNotice }"
       :tabindex="canDelete && popupEnabled ? 0 : undefined"
       :aria-keyshortcuts="canDelete && popupEnabled ? 'Shift+F10 ContextMenu' : undefined"
       @keydown="onContextShortcut($event, 'message')">
      {{ isGroupNotice ? groupNoticeDisplayText : (isPatRow ? patDisplayText : `${mine ? '你' : name}撤回了一条消息`) }}
      <button v-if="isRevoked && mine && canReedit" type="button" class="message-row__reedit"
              @click.stop="emit('reedit', message.msgId)">重新编辑</button>
    </p>
    <div v-else class="message-row__line">
      <component :is="avatarInteractive ? 'button' : 'span'" class="message-row__avatar"
                 v-shared="{ name: MOMENT_AVATAR_NAME, id: message.senderId, instance: `chat-message:${message.msgId || message.clientMsgId}`, optOut: !!senderDomain || !message.senderId || !(message.msgId || message.clientMsgId) }"
                 :type="avatarInteractive ? 'button' : undefined"
                 :aria-label="avatarInteractive ? avatarLabel : undefined"
                 :aria-keyshortcuts="avatarInteractive && popupEnabled ? 'Shift+F10 ContextMenu' : undefined"
                 @click="onAvatarClick" @contextmenu="onAvatarContextmenu"
                 @keydown="onContextShortcut($event, mine ? 'message' : 'avatar')">
        <AvatarPendant :name="name" :src="avatar" :size="36" :frame="appearance.avatarFrameId" />
      </component>
      <div class="message-row__body">
        <div v-if="inApp && selectable" class="message-row__selection" role="group" aria-label="文字选择"
             @pointerdown.stop.prevent @mousedown.prevent @click.stop>
          <button type="button" @click="copySelection">复制所选文字</button>
          <button type="button" @click="enableSelect">全选</button>
        </div>
        <time v-if="hoverTime" class="message-row__hover-time">{{ hoverTime }}</time>
        <span v-if="showSender" class="message-row__sender">
          <span v-if="showName" class="message-row__sender-name">{{ name }}</span>
          <span v-if="senderDomain" class="message-row__sender-origin" :title="senderDomain">{{ senderDomain }}</span>
          <span v-if="showName && senderRoleLabel" class="message-row__role" :class="{ 'is-bot': isBotMessage }">{{ senderRoleLabel }}</span>
          <template v-if="showName && visibleSiteBadges.length">
            <span v-for="badge in visibleSiteBadges" :key="badge.label" class="message-row__site-badge"
                  :class="badge.tone === 'accent' ? 'is-accent' : 'is-neutral'">{{ badge.label }}</span>
          </template>
          <ImTitleStrip :titles="appearance.titles" />
        </span>
        <!-- 游戏对局邀请卡片（msgType=7，持久化系统消息）：专属游戏 Logo 与主题化对战卡片 -->
        <GameInviteCard
          v-if="gameInvite"
          class="message-row__game-card"
          :invite="gameInvite"
          :copy-mode="Boolean(overlayTarget)"
          @open="openGameRoom(gameInvite.roomId, gameInvite.gameType, gameInvite.status)"
        />
        <!-- 外站机器人的权限申请或执行确认 -->
        <FederationCard v-else-if="message.federationCard && !isRevoked" :message="message" :read-only="archived" />
        <!-- 群机器人操作确认卡片（msgType=13）：确认指令作为消息发回当前群。 -->
        <BotApproval v-else-if="Number(message.msgType) === 13" :message="message" :archived="archived" />
        <!-- 群任务卡片（msgType=10，2026-12-09 群协作）：确认跟踪 + 到点提醒，点击看确认名单 -->
        <div v-else-if="taskCard" class="message-row__collab-card" role="group" aria-label="群任务卡片">
          <header @click="emit('open-task', { taskId: taskCard.taskId, groupId: message.groupId })">
            <span class="message-row__collab-icon is-task"><AppIcon name="check" :size="15" /></span>
            <strong class="message-row__collab-title">{{ taskCard.title }}</strong>
            <em class="message-row__collab-chip" :class="taskStatusClass">{{ taskStatusLabel }}</em>
          </header>
          <p v-if="taskDetail?.description" class="message-row__collab-desc">{{ taskDetail.description }}</p>
          <p v-if="taskCard.remindTime" class="message-row__collab-meta">
            <AppIcon name="clock" :size="12" />
            提醒 {{ taskCard.remindTime }}<template v-if="taskDetail?.remindSent"> · 已提醒</template>
          </p>
          <p class="message-row__collab-stats" :data-tone="taskStatsDone ? 'done' : undefined">
            <template v-if="taskDetail">
              确认 {{ taskDetail.confirmedCount }}/{{ taskDetail.total }}
              <template v-if="taskDetail.total - taskDetail.confirmedCount > 0">
                · 待确认 {{ taskDetail.pendingCount }} 人
              </template>
              <template v-else> · 全部已确认</template>
            </template>
            <template v-else>确认名单加载中…</template>
          </p>
          <footer>
            <button v-if="!archived && taskDetail?.status === 0 && taskDetail.myConfirmed === false"
                    type="button" class="message-row__collab-action is-primary"
                    :disabled="Boolean(taskActing)" @click="confirmTask">
              <AppIcon name="check" :size="12" /> {{ taskActing === 'confirm' ? '确认中…' : '我确认' }}
            </button>
            <button v-else-if="taskDetail?.status === 0 && taskDetail.myConfirmed === true"
                    type="button" class="message-row__collab-action is-done" disabled>
              <AppIcon name="check" :size="12" /> 已确认
            </button>
            <!-- 创建者快捷操作：取消/完结不进详情（collab_event 实时同步全员卡片状态） -->
            <template v-if="canFinishTask">
              <button type="button" class="message-row__collab-action" :disabled="Boolean(taskActing)"
                      @click="finishTask(true)">
                {{ taskActing === 'cancel' ? '取消中…' : '取消' }}
              </button>
              <button type="button" class="message-row__collab-action" :disabled="Boolean(taskActing)"
                      @click="finishTask(false)">
                {{ taskActing === 'finish' ? '完结中…' : '完结' }}
              </button>
            </template>
            <button type="button" class="message-row__collab-action"
                    @click.stop="emit('open-task', { taskId: taskCard.taskId, groupId: message.groupId })">
              查看名单
            </button>
          </footer>
        </div>
        <!-- 群投票卡片（msgType=11）：单选/多选 + 实时统计，点击进投票详情 -->
        <div v-else-if="voteCard" class="message-row__collab-card is-vote" role="group" aria-label="群投票卡片">
          <header @click="emit('open-vote', { voteId: voteCard.voteId, groupId: message.groupId })">
            <span class="message-row__collab-icon is-vote"><AppIcon name="chart" :size="15" /></span>
            <strong class="message-row__collab-title">{{ voteCard.title }}</strong>
            <em class="message-row__collab-chip">{{ voteCard.mode === 2 ? '多选' : '单选' }}</em>
            <em class="message-row__collab-chip" :class="voteClosed ? 'is-muted-chip' : 'is-active-chip'">
              {{ voteClosed ? '已截止' : '投票中' }}
            </em>
          </header>
          <ul v-if="voteOptions.length" class="message-row__collab-options" aria-label="投票选项统计">
            <li v-for="option in voteOptions" :key="option.optionId ?? option.content">
              <span class="message-row__collab-option-label">{{ option.content }}</span>
              <span class="message-row__collab-option-bar" aria-hidden="true">
                <i :style="{ width: voteBarWidth(option) }"></i>
              </span>
              <span class="message-row__collab-option-count">
                {{ voteDetail ? `${option.ballotCount}票 · ${votePercent(option)}` : '投票查看' }}
              </span>
            </li>
          </ul>
          <p v-else class="message-row__collab-meta">选项加载中…</p>
          <footer>
            <button type="button" class="message-row__collab-action is-primary"
                    @click.stop="emit('open-vote', { voteId: voteCard.voteId, groupId: message.groupId })">
              {{ voteClosed || archived ? '查看结果' : voteDetail?.myOptionIds?.length ? '改票' : '参与投票' }}
              <AppIcon name="arrow-right" :size="12" />
            </button>
            <span v-if="voteDetail" class="message-row__collab-stats" data-tone="plain">{{ voteDetail.totalVoters }} 人已投</span>
          </footer>
        </div>
        <!-- 合并发送的多张图（≥2 张同批次）：层叠轮播 / 九宫格展开；菜单动作作用于当前这张 -->
        <div v-else-if="stackItems" class="message-row__imagewrap message-row__imagestack">
          <ImageStack v-model:active="stackActive" v-model:expanded="stackExpanded" :items="stackItems"
                      :mine="mine" :retry-enabled="retryEnabled" @open="openStackLightbox"
                      @retry="emit('retry', $event)" @discard="emit('delete-message', $event)" />
        </div>
        <figure v-else-if="isVideoGallery" class="message-row__gallery message-row__gallery--video">
          <div class="message-row__media-list">
            <div v-for="(item, index) in displayMediaItems" :data-media-index="index" :key="`${index}:${item.url}`">
              <template v-if="item.kind === 'video'">
                <VideoPlayer v-if="!failedGalleryVideos.has(item.url)" :src="item.url" :open-preview="() => openMedia(index)"
                           :label="item.alt || `第 ${index + 1} 项视频`" :contained="Boolean(overlayTarget)"
                           @error="failedGalleryVideos.add(item.url)" />
                <span v-else class="message-row__media-error">视频加载失败</span>
              </template>
              <button v-else type="button" class="message-row__image"
                      :aria-label="item.alt || `查看第 ${index + 1} 项图片`"
                      @click="openMedia(index)">
                <img v-resource-image :src="chatPreview(item.url)" :alt="item.alt || '图片消息'" loading="lazy" />
              </button>
            </div>
          </div>
          <figcaption v-if="captionRuns.runs.length" class="message-row__image-caption"><template
              v-for="(run, index) in captionRuns.runs" :key="index"><button
                v-if="run.type === 'emoji'" type="button" class="message-row__inline-emoji"
                :data-media-index="run.mediaIndex"
                :aria-label="run.emoji.alt || '查看表情大图'" @click="openImageLightbox(lightboxIndexOf(run.emoji.url))">
                <img v-resource-image :src="emojiPreview(run.emoji.url)" :alt="run.emoji.alt || '小表情'" loading="lazy"
                     :style="inlineEmojiStyle(run.emoji)" />
              </button><span
                v-else-if="run.type === 'mention'" class="message-row__mention"
                :class="{ 'is-me': isMentionMe(run.mention) }">{{ run.text }}</span><template
                v-else>{{ run.text }}</template></template></figcaption>
        </figure>
        <!-- 跨站/行内小表情（含纯小表情与“文字+小表情”混排）：保持在常规气泡内按小表情尺寸排布 -->
        <div v-else-if="isInlineEmojiBubble" class="message-row__bubble chat-bubble"
             :class="[hasMediaCaption ? 'message-row__bubble--emoji-mixed' : 'message-row__bubble--emoji-strip', { 'is-selectable': selectable }]"
             :data-bubble-theme="bubbleTheme"
             :data-chat-side="mine ? 'self' : undefined">
          <template v-if="captionRuns.hasInlineEmojis"><template
              v-for="(run, index) in captionRuns.runs" :key="index"><button
                v-if="run.type === 'emoji'" type="button" class="message-row__inline-emoji"
                :data-media-index="run.mediaIndex"
                :aria-label="run.emoji.alt || '查看表情大图'" @click="openImageLightbox(lightboxIndexOf(run.emoji.url))">
                <img v-resource-image :src="emojiPreview(run.emoji.url)" :alt="run.emoji.alt || '小表情'" loading="lazy"
                     :style="inlineEmojiStyle(run.emoji)" />
              </button><span
                v-else-if="run.type === 'mention'" class="message-row__mention"
                :class="{ 'is-me': isMentionMe(run.mention) }">{{ run.text }}</span><template
                v-else>{{ run.text }}</template></template></template>
          <template v-else>
            <span v-if="captionRuns.runs.length" class="message-row__emoji-strip-text"><template
                v-for="(run, index) in captionRuns.runs" :key="index"><span
                  v-if="run.type === 'mention'" class="message-row__mention"
                  :class="{ 'is-me': isMentionMe(run.mention) }">{{ run.text }}</span><template
                  v-else>{{ run.text }}</template></template></span>
            <template v-if="inlineEmojiItems.length > 1">
              <button v-for="(item, index) in inlineEmojiItems" :data-media-index="index" :key="index" type="button" class="message-row__inline-emoji"
                      :aria-label="item.alt || `查看第 ${index + 1} 个表情`" @click="openImageLightbox(lightboxIndexOf(item.url))">
                <img v-resource-image :src="emojiPreview(item.url)" :alt="item.alt || '小表情'" loading="lazy"
                     :style="inlineEmojiStyle(item)" @load="onGalleryImageLoad(index, $event)" />
              </button>
            </template>
            <button v-else type="button" class="message-row__inline-emoji"
                    :aria-label="media.alt || '查看表情大图'"
                    :disabled="message.failed || (message.pending && message.uploading)"
                    @click="openImageLightbox(0)">
              <img v-if="imageSrc && !imageFailed" v-resource-image :src="emojiPreview(imageSrc)"
                   :alt="media.alt || '小表情'" loading="lazy" :style="inlineEmojiStyle(media)"
                   @error="onImageError" />
              <span v-else class="message-row__media-error">表情加载失败</span>
            </button>
          </template>
        </div>
        <figure v-else-if="media?.kind === 'image' && displayGalleryImages.length > 1" class="message-row__gallery">
          <!-- 层叠时容器代表当前这张，展开后由每格各自标出序号，右键引用才能对应到具体图片 -->
          <div class="message-row__imagestack" :data-media-index="galleryExpanded ? undefined : galleryStack[galleryActive]?.mediaIndex">
            <ImageStack v-model:active="galleryActive" v-model:expanded="galleryExpanded" :items="galleryStack" :mine="mine"
                        @open="openMedia(galleryStack[$event].mediaIndex)"
                        @load="onGalleryImageLoad" />
          </div>
          <figcaption v-if="captionRuns.runs.length" class="message-row__image-caption"><template
              v-for="(run, index) in captionRuns.runs" :key="index"><button
                v-if="run.type === 'emoji'" type="button" class="message-row__inline-emoji"
                :data-media-index="run.mediaIndex"
                :aria-label="run.emoji.alt || '查看表情大图'" @click="openImageLightbox(lightboxIndexOf(run.emoji.url))">
                <img v-resource-image :src="emojiPreview(run.emoji.url)" :alt="run.emoji.alt || '小表情'" loading="lazy"
                     :style="inlineEmojiStyle(run.emoji)" />
              </button><span
                v-else-if="run.type === 'mention'" class="message-row__mention"
                :class="{ 'is-me': isMentionMe(run.mention) }">{{ run.text }}</span><template
                v-else>{{ run.text }}</template></template></figcaption>
        </figure>
        <!-- 图片消息：本地预览/远端图；上传中转圈，失败显示原因和重发按钮 -->
        <div v-else-if="media?.kind === 'image'" class="message-row__imagewrap" :class="{ 'is-sticker': isSticker, 'is-photo': !isSticker }"
             :style="imageWrapStyle">
          <button type="button" class="message-row__image" aria-label="查看大图"
                  :class="{ 'has-thumbnail': imageSrc && !imageFailed }"
                  :disabled="message.failed || (message.pending && message.uploading)"
                  @click="openMedia(0)">
            <img v-if="imageSrc && !imageFailed" v-resource-image :src="imageThumbSrc"
                 :alt="primaryImageItem?.alt || media.alt || (isSticker ? '表情图片' : '图片消息')" loading="lazy"
                 @load="photoSize = naturalSize($event.target)" @error="onImageError" />
            <span v-else-if="message.pending && message.uploading" class="message-row__placeholder">图片上传中…</span>
            <span v-else class="message-row__media-error">{{ message.failed ? (imageSrc ? '图片发送失败' : '图片上传失败') : '图片加载失败' }}</span>
            <span v-if="!isSticker && photo.label && !imageFailed" class="message-row__shape">{{ photo.label }}</span>
          </button>
          <div v-if="message.pending && message.uploading" class="message-row__overlay">
            <span class="message-row__spinner"></span>
          </div>
          <div v-else-if="message.failed" class="message-row__overlay is-failed">
            <span class="message-row__overlay-error">{{ message.retryError || '发送失败' }}</span>
            <FailedMessageActions v-if="!message.gallerySize" :retry-enabled="retryEnabled" :discardable="canDiscard(message)"
                                  @retry="emit('retry', message.clientMsgId)" @discard="emit('delete-message', message)" />
          </div>
          <p v-if="captionRuns.runs.length" class="message-row__image-caption"><template
              v-for="(run, index) in captionRuns.runs" :key="index"><button
                v-if="run.type === 'emoji'" type="button" class="message-row__inline-emoji"
                :data-media-index="run.mediaIndex"
                :aria-label="run.emoji.alt || '查看表情大图'" @click="openImageLightbox(lightboxIndexOf(run.emoji.url))">
                <img v-resource-image :src="emojiPreview(run.emoji.url)" :alt="run.emoji.alt || '小表情'" loading="lazy"
                     :style="inlineEmojiStyle(run.emoji)" />
              </button><span
                v-else-if="run.type === 'mention'" class="message-row__mention"
                :class="{ 'is-me': isMentionMe(run.mention) }">{{ run.text }}</span><template
                v-else>{{ run.text }}</template></template></p>
        </div>
        <!-- 语音消息：点击播放/暂停；全站同一时刻只出一条声，播完自动接下一条 -->
        <div v-else-if="media?.kind === 'voice'" class="message-row__voice-wrap">
          <button type="button" class="message-row__voice chat-bubble" :class="{ 'is-playing': playing }"
                  :style="{ '--voice-length': voiceBubbleWidth }"
                  :data-bubble-theme="bubbleTheme"
                  :data-chat-side="mine ? 'self' : undefined"
                  :aria-label="voiceLabel" @click="toggleVoice">
            <AppIcon :name="playing ? 'pause' : 'play'" :size="13" />
            <i class="message-row__voice-bar"></i><i class="message-row__voice-bar"></i><i class="message-row__voice-bar"></i><i class="message-row__voice-bar"></i><i class="message-row__voice-bar"></i>
            <span v-if="message.pending && message.uploading">语音上传中…</span>
            <span v-else>{{ voiceFailed ? '语音加载失败' : `${voiceSeconds}"` }}</span>
            <!-- 未听角标：别人发来且这台设备上还没放过 -->
            <i v-if="voiceUnheard" class="message-row__voice-dot" aria-hidden="true"></i>
          </button>
          <div v-if="canTranscribe" class="message-row__voice-transcript">
            <button type="button" class="message-row__voice-transcribe" :disabled="transcribeState === 'loading'"
                    @click.stop="transcribeVoice">
              <AppIcon name="message" :size="12" />
              {{ transcribeState === 'loading' ? '转写中…' : (transcribeText ? '收起文字' : (providedTranscript ? '查看文字' : '转文字')) }}
            </button>
            <p v-if="transcribeText" class="message-row__voice-transcript-text">{{ transcribeText }}</p>
            <p v-else-if="transcribeState === 'error'" class="message-row__voice-transcript-error">{{ transcribeError }}</p>
          </div>
        </div>
        <!-- 视频消息（msgType=6）：本地上屏用 objectURL 预览，送达后用远端地址；controls 行内播放 -->
        <div v-else-if="media?.kind === 'video'" class="message-row__videowrap"
             :class="{ 'is-uploading': message.pending && message.uploading }">
          <div class="message-row__video-frame">
            <VideoPlayer v-if="videoSrc && !videoFailed" :key="videoSrc" :src="videoSrc" :open-preview="message.msgId ? () => openMedia(0) : undefined" :duration="media.duration"
                       :disabled="Boolean(message.failed || (message.pending && message.uploading))"
                       :contained="Boolean(overlayTarget)" @error="videoFailed = true" />
            <span v-else-if="message.pending && message.uploading" class="message-row__placeholder">视频上传中…</span>
            <span v-else class="message-row__media-error">{{ message.failed ? (videoSrc ? '视频发送失败' : '视频上传失败') : '视频加载失败' }}</span>
            <div v-if="message.pending && message.uploading" class="message-row__overlay">
              <span class="message-row__spinner"></span>
            </div>
            <div v-else-if="message.failed" class="message-row__overlay is-failed">
              <span class="message-row__overlay-error">{{ message.retryError || '发送失败' }}</span>
              <FailedMessageActions :retry-enabled="retryEnabled" :discardable="canDiscard(message)"
                                    @retry="emit('retry', message.clientMsgId)" @discard="emit('delete-message', message)" />
            </div>
          </div>
          <p v-if="captionRuns.runs.length" class="message-row__image-caption"><template
              v-for="(run, index) in captionRuns.runs" :key="index"><button
                v-if="run.type === 'emoji'" type="button" class="message-row__inline-emoji"
                :data-media-index="run.mediaIndex"
                :aria-label="run.emoji.alt || '查看表情大图'" @click="openImageLightbox(lightboxIndexOf(run.emoji.url))">
                <img v-resource-image :src="emojiPreview(run.emoji.url)" :alt="run.emoji.alt || '小表情'" loading="lazy"
                     :style="inlineEmojiStyle(run.emoji)" />
              </button><span
                v-else-if="run.type === 'mention'" class="message-row__mention"
                :class="{ 'is-me': isMentionMe(run.mention) }">{{ run.text }}</span><template
                v-else>{{ run.text }}</template></template></p>
        </div>
        <div v-else-if="isAttachment" class="message-row__file chat-bubble"
             :data-bubble-theme="bubbleTheme" :data-chat-side="mine ? 'self' : undefined">
          <span class="message-row__file-mark"><AppIcon name="file" :size="20" /></span>
          <button type="button" class="message-row__file-copy" :disabled="!canDownloadAttachment || downloadingAttachment"
                  :aria-label="(previewable ? '预览 ' : '保存 ') + (attachment?.name || '附件不可用')"
                  :title="attachment?.name" @click="previewable ? fileDialog = 'preview' : requestDownload($event)">
            <strong>{{ attachment?.name || '附件不可用' }}</strong>
            <small v-if="downloadingAttachment">正在下载…</small>
            <small v-else-if="message.uploading">{{ message.uploadPercent === 100 ? '正在校验…' : '上传中 ' + (message.uploadPercent || 0) + '%' }}</small>
            <small v-else-if="attachment">{{ formatAttachmentSize(attachment.size) }} · {{ previewable ? '点击预览' : '下载文件' }}</small>
          </button>
          <button v-if="canDownloadAttachment" type="button" class="message-row__file-download"
                  :aria-label="'下载 ' + attachment.name" :disabled="downloadingAttachment" @click="requestDownload">
            <AppIcon name="download" :size="17" />
          </button>
        </div>
        <!-- 引用回复：气泡内上方为被引用片段（点击跳到原消息），下方为正文；
             被引用的是图片/视频且本地可解析时显示缩略图，否则回退占位文案 -->
        <div v-else-if="quoteData" class="message-row__bubble message-row__bubble--quote chat-bubble"
             :data-bubble-theme="bubbleTheme"
             :data-chat-side="mine ? 'self' : undefined"
             :class="{ 'is-selectable': selectable }">
          <div class="message-row__quoted" role="button" tabindex="0" title="查看被引用的消息"
               @click.stop="onQuotedClick"
               @keydown.enter.prevent="onQuotedClick">
            <b>{{ quoteData.quoteSender }}</b><template v-if="quotedMedia"><img
              v-if="quotedMedia.kind === 'image'" v-resource-image class="message-row__quoted-media"
              :src="quotedThumbSrc" alt="" loading="lazy" /><span
              v-else class="message-row__quoted-media message-row__quoted-media--video"><VideoCover :src="quotedMedia.url" /><i
                class="message-row__quoted-play"><AppIcon name="play" :size="10" /></i></span>
              <span v-if="quotedMedia.index != null"> {{ quoteData.quoteText }}</span></template><template
              v-else><template v-for="(part, index) in quoteParts" :key="index"><span
                v-if="part.face" v-face="part.face" role="img" :aria-label="part.face.name" /><template
                v-else>{{ part.text }}</template></template></template>
          </div>
          <ChatMarkdown
            v-if="isMarkdownText"
            class="message-row__quote-text"
            :text="shownTextBody" :animate-faces="animateIn"
            :mention-list="message.mentionList"
            :format-mention="mentionDisplayText"
            :is-mention-me="isMentionMe"
          />
          <span v-else class="message-row__quote-text"><template
              v-for="(segment, index) in richTextSegments" :key="index"><span
                v-if="segment.type === 'mention'" class="message-row__mention"
                :class="{ 'is-me': isMentionMe(segment.mention) }">{{ segment.text }}</span><a
                v-else-if="segment.type === 'link'" :href="segment.url" class="message-row__link"
                target="_blank" rel="noopener noreferrer" @click.stop>{{ segment.text }}</a><span v-else v-face-text="{ text: segment.text, animate: animateIn }" v-text="segment.text" /></template></span>
        </div>
        <!-- 文字消息（支持 Markdown 富文本；纯 emoji 放大；群聊 @提及高亮；内嵌链接可点击） -->
        <div v-else-if="!hasStandaloneMusicCard && isMarkdownText"
             class="message-row__bubble message-row__bubble--markdown chat-bubble"
             :class="{ 'is-selectable': selectable }"
             :data-bubble-theme="bubbleTheme"
             :data-chat-side="mine ? 'self' : undefined">
          <ChatMarkdown
            :text="shownTextBody" :animate-faces="animateIn"
            :mention-list="message.mentionList"
            :format-mention="mentionDisplayText"
            :is-mention-me="isMentionMe"
          />
        </div>
        <p v-else-if="!hasStandaloneMusicCard" class="message-row__bubble chat-bubble" :class="{ 'is-big-emoji': isBigEmoji, 'is-selectable': selectable }"
           :data-bubble-theme="isBigEmoji ? undefined : bubbleTheme"
           :data-chat-side="mine ? 'self' : undefined"><template
            v-for="(segment, index) in richTextSegments" :key="index"><span
              v-if="segment.type === 'mention'" class="message-row__mention"
              :class="{ 'is-me': isMentionMe(segment.mention) }">{{ segment.text }}</span><a
              v-else-if="segment.type === 'link'" :href="segment.url" class="message-row__link"
              target="_blank" rel="noopener noreferrer" @click.stop>{{ segment.text }}</a><span v-else v-face-text="{ text: segment.text, animate: animateIn }" v-text="segment.text" /></template></p>
        <ChatMusicCard v-if="!message.federationCard && musicShare" :key="primaryLinkUrl" :share="musicShare"
                       :message-text="rawTextBody" :preview="linkPreview" :original-url="primaryLinkUrl"
                       :data-bubble-theme="bubbleTheme" :data-chat-side="mine ? 'self' : undefined"
                       @keydown="onContextShortcut($event, 'message', $event.target)"
                       @click.capture="guardMusicCardClick" />
        <!-- 网页链接富媒体预览卡片（左图右文：真实封面图 + 标题 + 正文摘要 + 站点来源，气泡内保留可复制链接） -->
        <a v-else-if="!message.federationCard && showRichLinkCard"
           :href="linkPreview.url" target="_blank" rel="noopener noreferrer"
           class="message-row__link-card is-attached"
           :class="{ 'has-cover': Boolean(linkPreview.image && !linkImageFailed), 'is-loading': Boolean(linkPreview.loading && !linkPreview.resolved) }"
           :title="linkPreview.url" @click="onLinkCardClick">
          <span v-if="linkPreview.image && !linkImageFailed" class="message-row__link-card-media">
            <img :src="imageVariant(linkPreview.image)" alt="" class="message-row__link-card-thumb"
                 referrerpolicy="no-referrer" loading="lazy" @error="linkImageFailed = true" />
          </span>
          <span class="message-row__link-card-body">
            <strong class="message-row__link-card-title">{{ linkPreview.title }}</strong>
            <small v-if="linkPreview.description" class="message-row__link-card-desc">{{ linkPreview.description }}</small>
            <small v-else-if="linkPreview.loading" class="message-row__link-card-desc">正在解析网页内容预览…</small>
            <span class="message-row__link-card-meta">
              <img v-if="linkPreview.favicon && !linkFaviconFailed" :src="imageVariant(linkPreview.favicon, 's')" alt=""
                   class="message-row__link-card-favicon" referrerpolicy="no-referrer" @error="linkFaviconFailed = true" />
              <AppIcon v-else name="link" :size="12" class="message-row__link-card-icon" />
              <span>{{ linkCardMetaLabel }}</span>
            </span>
          </span>
        </a>
        <span v-if="mine && federationLocal"
              class="message-row__status chat-feedback">{{ federationLocal }}</span>
        <span v-if="mine && (showReceipt || statusMessage.pending || statusMessage.failed || federationPending || federationRejected || (federationConfirmed && !groupReadSummary))"
              class="message-row__status chat-feedback" :class="`is-${statusClass}`"
              :data-tone="statusClass === 'read' ? 'active' : statusClass === 'failed' ? 'error' : undefined">
          {{ statusText }}
          <button v-if="statusMessage.failed && canRetryInline" type="button" class="message-row__retry-inline"
                  :disabled="!retryEnabled" @click.stop="retryFailed">{{ stackItems ? '全部重试' : '重试' }}</button>
          <button v-if="!stackItems && canRetryInline && canDiscard(statusMessage)" type="button"
                  class="message-row__discard-inline" aria-label="删除失败消息"
                  @click.stop="emit('delete-message', statusMessage)">删除</button>
        </span>
        <button v-else-if="mine && groupReadSummary" type="button"
                class="message-row__group-read chat-feedback" :data-tone="groupAllRead ? 'active' : undefined"
                aria-haspopup="dialog"
                :aria-label="`${groupAllRead ? '全部已读，' : ''}${groupReadSummary.readCount} 人已读，查看已读人员`"
                @pointerdown.stop @click.stop="emit('group-readers', subject.msgId)">
          <AppIcon v-if="groupAllRead" name="check" :size="12" aria-hidden="true" />
          {{ groupReadSummary.readCount }} 人已读
        </button>
        <!-- 已读人数异步返回，先预留一行，避免跨页定位后原文被挤出视口。 -->
        <span v-else-if="mine && groupReadSummaries && subject.msgId && ![4, 8].includes(Number(subject.msgType))"
              aria-hidden="true" class="message-row__read-placeholder"></span>
        <FederatedMessageActions v-if="canReact || subject.edited || subject.reactions?.length"
                                 ref="federatedActions" :message="subject" :current-user-id="currentUserId"
                                 :can-react="canReact" :can-edit="canEditFederated" :container="overlayTarget"
                                 @update="im.applyMessageUpdate($event)" @notice="emit('notice', $event)" />
      </div>
    </div>
  </article>
  <ImageLightbox v-if="imagePreview" :visible="lightboxUrls.length > 0"
                 :container="overlayTarget"
                 :urls="lightboxUrls" :current="lightboxIdx" :video="!!lightboxItems[lightboxIdx]?.video"
                 @close="imagePreview = false" @step="onLightboxStep">
    <template #actions>
      <!-- 收藏为自定义表情（本设备），表情面板"收藏"Tab 一键直发 -->
      <button v-if="collectableUrl" type="button" class="message-lightbox__collect"
              :class="{ 'is-collected': collected }" :disabled="collecting" @click="collectSticker">
        <AppIcon name="smile" :size="15" />
        {{ collected ? '已收藏' : collecting ? '收藏中…' : '收藏为表情' }}
      </button>
    </template>
  </ImageLightbox>
  <!-- 头像和消息共用定位及键盘交互，动作按消息归属和入口决定。 -->
  <AttachmentPreview v-if="fileDialog && canDownloadAttachment" :file="attachment" :warning="fileDialog === 'warning'"
                     savable :save-error="saveError" @dismiss-error="saveError = ''"
                     @close="fileDialog = ''; saveError = ''" @confirm="fileDialog === 'warning' ? downloadAttachment($event) : requestDownload($event)" />
  <Teleport v-if="menuKind" :to="overlayTarget || 'body'">
    <div ref="menuElement" v-sliding-highlight="{ items: 'button' }" class="im-overlay message-menu" :class="{ 'is-app-grid': inApp && menuKind !== 'avatar' }" role="group"
         :aria-label="menuKind === 'avatar' ? '头像操作' : '消息操作'"
         :data-contained="overlayTarget ? '' : undefined" :style="menuPosition" @keydown="onMenuNavigation">
      <button v-for="action in menuActions" :key="action.key" type="button"
              :class="{ 'message-menu__danger': action.key === 'delete' }"
              @click="onMenuAction(action.key)">
        <AppIcon v-if="inApp && menuKind !== 'avatar'" :name="actionIcons[action.key] || 'more'" :size="21" />
        <span>{{ action.label }}</span>
      </button>
    </div>
  </Teleport>
</template>

<script>
// 所有气泡共用分词器，仅在第一条短表情需要计数时初始化。
let graphemeSegmenter
function emojiClusterCount(text) {
  if (typeof globalThis.Intl?.Segmenter !== 'function') return [...text].length
  graphemeSegmenter ??= new Intl.Segmenter(undefined, { granularity: 'grapheme' })
  return [...graphemeSegmenter.segment(text)].length
}
</script>

<script setup>
import VideoPlayer from '@/screen/shared/ui/VideoPlayer.vue'
import VideoCover from '@/screen/shared/ui/VideoCover.vue'
import BotApproval from './BotApproval.vue'
import { imageVariant } from '@/utils/imageVariant'
import { mediaOf, saveMedia, saveLocal } from './chatMedia'
import { copyOriginal } from './originalClipboard'
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import './chat-appearance.css'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AvatarPendant from '@/screen/features/im/AvatarPendant.vue'
import ImTitleStrip from '@/screen/features/im/ImTitleStrip.vue'
import { useImStore } from '@/screen/app/store/im'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import FailedMessageActions from '@/screen/features/im/FailedMessageActions.vue'
import FederationCard from '@/screen/features/im/FederationCard.vue'
import FederatedMessageActions from '@/screen/features/im/FederatedMessageActions.vue'
import { vFace, vFaceText } from './faces/render'
import { faceByToken, splitFaces } from './faces/catalog'
import ChatMarkdown, { hasChatMarkdown } from '@/screen/features/im/ChatMarkdown.vue'
import GameInviteCard from '@/screen/features/im/GameInviteCard.vue'
import { chatImageLayout, naturalSize } from './chatImageLayout'
import ImageStack from '@/screen/features/im/ImageStack.vue'
import ChatMusicCard from '@/screen/features/im/ChatMusicCard.vue'
import { saveCustomSticker } from '@/screen/entities/im/customStickers'
import { isKnownBubbleTheme, isKnownTitle } from '@/screen/entities/im/appearance'
import { mediaPreviewText, chatPreview, emojiPreview, FILE_MESSAGE_TYPE, galleryItems, galleryQuoteIndex, isInlineEmojiGallery, isInlineEmojiMedia, isSmallEmojiDimensions, parseAttachmentContent, parseInlineEmojiCaption, parseMediaContent } from '@/screen/entities/im/media'
import { GROUP_NOTICE_MESSAGE_TYPE, formatGroupNotice } from '@/screen/entities/im/groupNotice'
import { extractUrls, fallbackLinkPreview, getCachedLinkPreview, loadLinkPreview, splitUrlSegments } from '@/screen/entities/im/linkPreview'
import { isStandaloneMusicShare, readCatalogMusicShare, resolveMusicShare } from '@/screen/entities/im/musicShare'
import { displayedMention, splitMessageMentions } from '@/screen/entities/im/mentions'
import { getToken } from '@/screen/shared/api/token'
import { inApp } from '@/screen/shared/native'
import { downloadImAttachment } from '@/screen/entities/im/api'
import AttachmentPreview from './AttachmentPreview.vue'
import { formatAttachmentSize, previewKind, warnBeforeDownload } from '@/screen/entities/im/attachmentFiles'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useVoicePlaybackStore } from '@/screen/app/store/voicePlayback'
import { MOMENT_AVATAR_NAME } from '@/screen/shared/motion/viewTransition/scopes'
import { vShared } from '@/screen/shared/motion/viewTransition/sharedElement'
import { copyText } from '@/utils/clipboard'
import { isJustArrived, useStreamedText } from '@/screen/features/im/streamedText'
import { authApi } from '@/screen/shared/api/request'

const remarkStore = useRemarkStore()
const voicePlayback = useVoicePlaybackStore()

/** 他人展示名：本人设置的备注优先，回退快照/兜底值（拍一拍、@提及等快照场景统一口径） */
function displayNameOf(userId, fallback) {
  return im.groupDisplayName(props.message.groupId, userId, String(fallback || ''))
}

const props = defineProps({
  message: { type: Object, required: true },
  rowKey: { type: [String, Number], default: '' },
  animateIn: { type: Boolean, default: false },
  /** 合并发送的同批次图片消息（父级 buildMessageRows 折叠，按序号排好；非批次为 null） */
  stack: { type: Array, default: null },
  mine: { type: Boolean, default: false },
  showTime: { type: Boolean, default: false },
  name: { type: String, default: '' },
  avatar: { type: String, default: '' },
  /** 已读/送达状态行：群聊无单接收者回执语义，传 false 隐藏 */
  showReceipt: { type: Boolean, default: true },
  groupReadSummaries: { type: Map, default: null },
  retryEnabled: { type: Boolean, default: true },
  popupEnabled: { type: Boolean, default: true },
  overlayTarget: { type: Object, default: null },
  /** 发送者昵称行：群聊传 true（单聊对方身份固定，无需重复展示） */
  showName: { type: Boolean, default: false },
  /** 当前登录用户ID（群聊 @提及 里"提及我"的强高亮判定） */
  currentUserId: { type: [String, Number], default: null },
  /** 群聊才开放头像菜单 @（提及仅群聊有语义） */
  canMention: { type: Boolean, default: false },
  canReedit: Boolean,
  canPat: { type: Boolean, default: true },
  /** 群聊内是否允许向跨站成员直接发起私聊 */
  canDirectMessage: { type: Boolean, default: false },
  senderDomain: { type: String, default: '' },
  senderAddress: { type: String, default: '' },
  archived: Boolean,
  senderRole: { type: Number, default: 0 },
  senderSiteBadges: { type: Array, default: () => [] },
  appearance: { type: Object, default: () => ({}) },
  canPin: { type: Boolean, default: false },
  pinned: { type: Boolean, default: false },
  /** 合并图片按当前作用对象判定，而不是按叠图首张。 */
  pinnedMessageIds: { type: Set, default: null },
  /** 在已加载的消息中查找引用来源，解析查看者自己的称呼和媒体缩略图。 */
  resolveQuote: Function,
  /** 返回某条语音之后紧挨着的下一条可播放语音，供播完自动连播；没有则返回 null */
  nextVoiceMessage: Function
})

const emit = defineEmits(['preview-media', 'retry', 'bot-profile', 'peer', 'quote', 'revoke', 'reedit', 'delete-message', 'notice', 'jump', 'mention', 'pat',
  'message-federated', 'group-readers', 'open-task', 'open-vote', 'favorite', 'pin', 'unpin'])

const isBotMessage = computed(() => props.message.senderBot === true || Number(props.message.senderId) === -2 || props.senderRole === 4)
const avatarLabel = computed(() => {
  if (isBotMessage.value) return `查看 AI 资料 · ${props.name || '群机器人'}`
  return props.senderDomain ? `${props.name || '远端成员'}的操作` : `查看${props.name || '发送者'}资料`
})
const senderRoleLabel = computed(() => {
  if (isBotMessage.value) return 'AI 机器人'
  if (props.senderRole === 1) return '群主'
  return props.senderRole === 2 ? '管理员' : ''
})
const visibleSiteBadges = computed(() => {
  if (isBotMessage.value || !Array.isArray(props.senderSiteBadges)) return []
  return props.senderSiteBadges.filter((item) => item && typeof item.label === 'string' && item.label.trim())
})
const showSender = computed(() => {
  const titles = props.appearance.titles
  const hasTitles = Array.isArray(titles) && titles.some(isKnownTitle)
  return hasTitles || (props.showName && (!props.mine || Boolean(senderRoleLabel.value) || visibleSiteBadges.value.length > 0))
})
const bubbleTheme = computed(() => {
  const theme = props.appearance.bubbleThemeId
  return theme && isKnownBubbleTheme(theme) ? theme : undefined
})

// ---- 合并发送的叠图（同批次 ≥2 张才叠；只剩 1 张——其余被撤回/未到——退回普通单图） ----
const stackMessages = computed(() => (props.stack && props.stack.length >= 2 ? props.stack : null))
const stackActive = ref(0)
const stackExpanded = ref(false)

function revealStackItem(id) {
  const index = stackMessages.value?.findIndex(msg => String(msg.msgId) === String(id))
  if (index >= 0) {
    stackActive.value = index
    stackExpanded.value = false
  }
}

const stackItems = computed(() => {
  if (!stackMessages.value) return null
  return stackMessages.value.map((msg) => {
    const parsed = parseMediaContent(msg)
    const src = msg.localPreview || parsed?.url || ''
    return {
      // 发送中→送达后 msgId 才出现，key 优先取 clientMsgId 保持卡片稳定不重挂
      key: msg.clientMsgId || msg.msgId,
      src,
      width: parsed?.width,
      height: parsed?.height,
      video: Number(msg.msgType) === 6,
      thumb: msg.localPreview || Number(msg.msgType) === 6 ? src : chatPreview(src),
      status: msg.failed ? 'failed' : (msg.pending && msg.uploading ? 'uploading' : 'ok'),
      error: msg.retryError || '',
      clientMsgId: msg.clientMsgId,
      discardable: canDiscard(msg),
      message: msg
    }
  })
})

/** 当前"作用对象"：叠图时是正在看的那张，否则就是本条消息——菜单（引用/撤回/复制/收藏）都对它生效 */
const subject = computed(() => {
  const list = stackMessages.value
  if (!list) return props.message
  return list[Math.min(stackActive.value, list.length - 1)] || props.message
})

const federatedActions = ref(null)
const canReactToFederated = computed(() => !props.archived && Boolean(subject.value.msgId && subject.value.federationId)
  && Number(subject.value.msgType) !== 4 && (subject.value.federationStatus === 'confirmed' || Number(subject.value.federationSeq) > 0))
// 未进入联邦的单聊和群消息走本站回应接口；待联邦确认的消息先不开放。类型与后端可回应的消息一致。
const canReactLocally = computed(() => !props.archived && Boolean(subject.value.msgId) && !subject.value.federationId
  && subject.value.federationStatus !== 'pending' && [1, 2, 3, 5, 6, 7, FILE_MESSAGE_TYPE].includes(Number(subject.value.msgType)))
const canReact = computed(() => canReactToFederated.value || canReactLocally.value)
const canEditFederated = computed(() => canReactToFederated.value && props.mine && [1, 5].includes(Number(subject.value.msgType)))

const groupReadSummary = computed(() => props.groupReadSummaries?.get(String(subject.value.msgId)))
const groupAllRead = computed(() => Boolean(groupReadSummary.value?.recipientCount
  && groupReadSummary.value.readCount === groupReadSummary.value.recipientCount))

// 状态行取"最需要关注"的那条：有失败看失败，其次发送中，否则看已读水位最低的（整组都已读才显示已读）
const statusMessage = computed(() => {
  const list = stackMessages.value
  if (!list) return props.message
  return list.find((msg) => msg.failed) || list.find((msg) => msg.pending)
    || list.reduce((low, msg) => (Number(msg.status || 0) < Number(low.status || 0) ? msg : low), list[0])
})

/** 叠图里一次重发所有失败的张 */
function retryFailed() {
  const list = stackMessages.value
  if (!list) { emit('retry', props.message.clientMsgId); return }
  list.filter((msg) => msg.failed).forEach((msg) => emit('retry', msg.clientMsgId))
}

function canDiscard(message) {
  return props.mine && message.failed && !message.msgId && Boolean(message.clientMsgId)
}

// 灯箱：叠图时翻阅整组（只含已有可显示地址的张），翻页同步当前卡片
const lightboxItems = computed(() => (stackItems.value || [])
  .map((item, index) => ({ ...item, index }))
  .filter((item) => item.src))
const lightboxIdx = ref(0)
const lightboxUrls = computed(() => stackItems.value
  ? lightboxItems.value.map((item) => item.src)
  : allMediaItems.value.map((item) => item.url).filter(Boolean))

function lightboxIndexOf(url) {
  if (!url) return 0
  const index = lightboxUrls.value.indexOf(url)
  return index >= 0 ? index : 0
}

function syncPreviewCard({ id, index }) {
  const position = stackMessages.value?.findIndex(msg => String(msg.msgId) === String(id))
  if (position >= 0) stackActive.value = position
  else revealGalleryItem(index)
}
function openMedia(index, message = props.message) {
  const item = mediaOf(message).find(entry => entry.index === index)
  if (item) emit('preview-media', item)
  else openImageLightbox(index)
}
function openImageLightbox(index) {
  lightboxIdx.value = index
  imagePreview.value = true
}

function openStackLightbox(index) {
  const position = lightboxItems.value.findIndex((item) => item.index === index)
  if (position < 0) return
  stackActive.value = index
  if (mediaOf(stackMessages.value[index]).length) openMedia(0, stackMessages.value[index])
  else openImageLightbox(position)
}

function onLightboxStep(delta) {
  const next = Math.min(Math.max(lightboxIdx.value + delta, 0), lightboxUrls.value.length - 1)
  lightboxIdx.value = next
  // 关闭灯箱后叠图停在最后看的那张；"收藏表情/复制"也随之作用于它
  if (stackItems.value) stackActive.value = lightboxItems.value[next]?.index ?? stackActive.value
  else {
    const shown = galleryStack.value.findIndex((item) => item.src === lightboxUrls.value[next])
    if (shown >= 0) galleryActive.value = shown
  }
}

// ---- 已撤回（msgType=4，服务端写入） ----
const isRevoked = computed(() => Number(props.message.msgType) === 4)

// ---- 群动态系统提醒（msgType=12，公告/群昵称/入退群/踢人/禁言/管理员等持久化动态） ----
const isGroupNotice = computed(() => Number(props.message.msgType) === GROUP_NOTICE_MESSAGE_TYPE)
const groupNoticeDisplayText = computed(() => {
  if (!isGroupNotice.value) return ''
  return formatGroupNotice(props.message.content, {
    currentUserId: props.currentUserId,
    resolveName: (id, fallback) => displayNameOf(id, fallback)
  })
})

// ---- 拍一拍提示行：本地乐观插行（msgType='pat' 字符串）或持久系统消息（msgType=8，2026-09-14 落库） ----
const isPatRow = computed(() => props.message.msgType === 'pat' || Number(props.message.msgType) === 8)

const patDisplayText = computed(() => {
  if (props.message.msgType === 'pat') return props.message.patText || ''
  // msgType=8：content 为快照 JSON，按视角拼口吻（无 currentUserId 时退化为名字口吻）；
  // 参与者名按本人备注优先解析（快照昵称是发送者视角定格，接收者各自看到自己的备注）
  try {
    const data = JSON.parse(props.message.content)
    const suffix = String(data.suffix || '')
    const action = String(data.action || '拍了拍')
    const actor = displayNameOf(data.actorId, data.actorNickName)
    const target = displayNameOf(data.targetId, data.targetNickName)
    const me = props.currentUserId != null && String(data.actorId) === String(props.currentUserId)
    const meTargeted = props.currentUserId != null && String(data.targetId) === String(props.currentUserId)
    if (me) return `你${action}${target}${suffix}`
    if (meTargeted) return `${actor}${action}你${suffix}`
    return `${actor}${action}${target}${suffix}`
  } catch {
    return '[拍一拍]'
  }
})

// ---- 游戏对局邀请卡片（msgType=7，系统消息）：content JSON，点击进入对局 ----
const GAME_INVITE_STATUS_LABELS = {
  PENDING: '待对方响应', ACCEPTED: '已接受', REJECTED: '已拒绝',
  CANCELED: '已取消', EXPIRED: '已过期', OPEN: '开放房间'
}

const gameInvite = computed(() => {
  if (Number(props.message.msgType) !== 7) return null
  try {
    const data = JSON.parse(props.message.content)
    if (!data || !data.roomId) return null
    return {
      roomId: Number(data.roomId),
      roomNo: String(data.roomNo || ''),
      gameName: String(data.gameName || ''),
      gameType: String(data.gameType || 'gomoku'),
      status: String(data.status || 'PENDING')
    }
  } catch {
    return null
  }
})

const gameInviteStatusLabel = computed(() =>
  GAME_INVITE_STATUS_LABELS[gameInvite.value?.status] || '')


async function openGameRoom(roomId, gameType, status) {
  if (!roomId) return
  const { gameOf } = await import('@/screen/features/game/gameRegistry')
  const game = gameOf(gameType || 'gomoku')
  // 卡片 content 自带 gameType（gomoku/ddz…）；未注册类型兜底五子棋房间路径
  const path = game ? game.roomPath(roomId) : `/game/gomoku/room/${roomId}`
  if (props.overlayTarget) {
    const copied = await copyText(new URL(path, window.location.origin).href)
    emit('notice', copied ? { message: '已复制房间链接', tone: 'success' } : { message: '未能复制房间链接' })
    return
  }
  if (status === 'OPEN') {
    try {
      if (gameType === 'gomoku') {
        const { joinGameRoom } = await import('@/screen/entities/game/api')
        await joinGameRoom(roomId)
      } else if (gameType === 'ddz') {
        const { joinDdzRoom } = await import('@/screen/entities/game/ddz')
        await joinDdzRoom(roomId, true)
      } else if (gameType === 'mahjong') {
        const { joinMahjongRoom } = await import('@/screen/entities/game/mahjong')
        await joinMahjongRoom(roomId, true)
      } else if (gameType === 'werewolf') {
        const { joinWerewolfRoom } = await import('@/screen/entities/game/werewolf')
        await joinWerewolfRoom(roomId, true)
      } else if (gameType === 'nms') {
        const { joinNmsRoom } = await import('@/screen/entities/game/nms')
        await joinNmsRoom(roomId, true)
      }
    } catch (error) {
      if (!/已在房间|已在该房间|房间已满/.test(String(error?.message || ''))) {
        emit('notice', { message: error?.message || '加入房间失败' })
        return
      }
    }
  }
  // 动态引入 router（与 notify.js 同款，规避组件与路由的静态循环依赖）
  const { default: router } = await import('@/router')
  router.push(path)
}

// ---- 群协作卡片（msgType=10 任务 / 11 投票，2026-12-09）：content JSON 快照 + store 实时统计 ----
const im = useImStore()

const taskCard = computed(() => {
  if (Number(props.message.msgType) !== 10) return null
  try {
    const data = JSON.parse(props.message.content)
    if (!data || Number(data.taskId) <= 0) return null
    return {
      taskId: Number(data.taskId),
      title: String(data.title || '群任务'),
      remindTime: String(data.remindTime || '')
    }
  } catch {
    return null
  }
})

const voteCard = computed(() => {
  if (Number(props.message.msgType) !== 11) return null
  try {
    const data = JSON.parse(props.message.content)
    if (!data || Number(data.voteId) <= 0) return null
    return {
      voteId: Number(data.voteId),
      title: String(data.title || '群投票'),
      mode: Number(data.mode) || 1,
      options: Array.isArray(data.options) ? data.options.map((item) => ({ content: String(item || '') })) : []
    }
  } catch {
    return null
  }
})

/** 卡片详情懒加载：content 只有快照，统计/名单来自 store 缓存（collab_event 实时刷新）。 */
const taskDetail = computed(() => (taskCard.value ? im.collabTasks[taskCard.value.taskId] || null : null))
const voteDetail = computed(() => (voteCard.value ? im.collabVotes[voteCard.value.voteId] || null : null))

/** 卡片详情懒加载：失败按 2s/4s/8s 退避重试（首屏 WS 到达早于旧缓存、瞬时网络抖动均可自愈）。 */
function loadCollabDetail(load, onCleanup) {
  let current = true
  let timer
  onCleanup(() => {
    current = false
    window.clearTimeout(timer)
  })

  function attemptLoad(attempt = 0) {
    if (!current) return
    load().catch(() => {
      if (!current || attempt >= 3) return
      timer = window.setTimeout(() => attemptLoad(attempt + 1), 2000 * 2 ** attempt)
    })
  }

  attemptLoad()
}

watch([taskCard, () => props.message.groupId], ([card, groupId], _, onCleanup) => {
  if (card && groupId) loadCollabDetail(() => im.ensureGroupTask(card.taskId, groupId), onCleanup)
}, { immediate: true })

watch([voteCard, () => props.message.groupId], ([card, groupId], _, onCleanup) => {
  if (card && groupId) loadCollabDetail(() => im.ensureGroupVote(card.voteId, groupId), onCleanup)
}, { immediate: true })

const TASK_STATUS_LABELS = { 0: '进行中', 1: '已完结', 2: '已取消' }
const taskStatusLabel = computed(() => TASK_STATUS_LABELS[taskDetail.value?.status] ?? '进行中')
const taskStatusClass = computed(() => {
  const status = taskDetail.value?.status ?? 0
  return status === 0 ? 'is-active-chip' : 'is-muted-chip'
})
const taskStatsDone = computed(() =>
  taskDetail.value && taskDetail.value.total > 0 && taskDetail.value.confirmedCount === taskDetail.value.total)

const taskActing = ref('')

/** 创建者可在卡片上直接取消/完结，无需进详情弹窗。 */
const canFinishTask = computed(() => {
  const detail = taskDetail.value
  return Boolean(!props.archived && detail && detail.status === 0 && detail.creatorId != null && props.currentUserId != null
    && String(detail.creatorId) === String(props.currentUserId))
})

async function confirmTask() {
  if (props.archived || !taskCard.value || taskActing.value) return
  taskActing.value = 'confirm'
  try {
    await im.confirmGroupTask(taskCard.value.taskId, props.message.groupId)
    emit('notice', { message: '已确认，名单已同步全员', tone: 'success' })
  } catch (error) {
    emit('notice', error)
  } finally {
    taskActing.value = ''
  }
}

async function finishTask(cancel) {
  if (!canFinishTask.value || taskActing.value) return
  taskActing.value = cancel ? 'cancel' : 'finish'
  try {
    await im.finishGroupTask(taskCard.value.taskId, cancel, props.message.groupId)
    emit('notice', { message: cancel ? '任务已取消' : '任务已完结', tone: 'success' })
  } catch (error) {
    emit('notice', error)
  } finally {
    taskActing.value = ''
  }
}

const voteClosed = computed(() => Number(voteDetail.value?.status ?? 0) === 1)

/** 投票选项列表：优先实时统计（含票数），未加载时退回卡片快照（仅选项名）。 */
const voteOptions = computed(() => {
  const detail = voteDetail.value
  if (detail?.options?.length) return detail.options
  return voteCard.value?.options || []
})

function voteTotalBallots() {
  return voteOptions.value.reduce((sum, option) => sum + Number(option.ballotCount || 0), 0)
}

function voteBarWidth(option) {
  const total = voteTotalBallots()
  if (!total || !option.ballotCount) return '0%'
  return `${Math.round((Number(option.ballotCount) / total) * 100)}%`
}

function votePercent(option) {
  const total = voteTotalBallots()
  if (!total) return '0%'
  return `${Math.round((Number(option.ballotCount || 0) / total) * 100)}%`
}

// ---- 引用回复（msgType=5）：content 四字段 JSON，解析失败退化为整段原文 ----
const quoteData = computed(() => {
  if (Number(props.message.msgType) !== 5) return null
  try {
    const data = JSON.parse(props.message.content)
    if (data && typeof data.text === 'string') {
      const text = String(data.quoteText || '')
      const sender = String(data.quoteSender || '')
      const preview = props.resolveQuote?.(data.quoteId, sender, text, props.message.quoteSenderId)
      return {
        quoteId: Number(data.quoteId) || 0,
        quoteText: preview?.snippet ?? text,
        quoteSender: preview?.sender ?? sender,
        media: preview?.media,
        text: data.text
      }
    }
  } catch { /* 非法内容兜底 */ }
  return { quoteText: '', quoteSender: '', text: props.message.content }
})

// 点击头像查看资料卡片（自己与他人的都弹出；自己的卡片可编辑签名/拍一拍用语）
function onAvatarClick(event) {
  if (avatarLongPress && event.detail !== 0) {
    avatarLongPress = false
    return
  }
  if (isBotMessage.value) {
    emit('bot-profile', props.message)
    return
  }
  if (props.senderDomain && avatarInteractive.value) {
    const avatar = event.currentTarget
    const rect = avatar.getBoundingClientRect()
    openMenu('avatar', rect.left, rect.bottom + 4, avatar)
    return
  }
  if (props.message.senderId && !props.senderDomain) emit('peer', props.message.senderId, event)
}

const avatarMenuActions = computed(() => {
  if (props.mine || !props.message.senderId) return []
  // @ 在上、拍一拍在下（微信顺序）；@ 仅群聊提供（单聊无提及语义，只剩拍一拍）
  const actions = []
  if (props.canMention) actions.push({ key: 'mention', label: `@ ${props.name || '他'}` })
  if (isBotMessage.value) return actions
  if (props.canPat && (!props.senderDomain || props.senderRole > 0)) actions.push({ key: 'pat', label: '拍一拍' })
  if (props.senderDomain && props.senderRole > 0) {
    if (props.canDirectMessage && (props.senderAddress || props.message.senderFederationId)) {
      actions.push({ key: 'message-federated', label: '去聊天' })
    }
    actions.push({ key: 'profile', label: '查看资料 / 备注' })
  }
  if (!props.senderDomain && canDelete.value) actions.push(deleteAction.value)
  return actions
})
const avatarInteractive = computed(() => isBotMessage.value
  ? true
  : Boolean(props.message.senderId && (!props.senderDomain || (props.popupEnabled && avatarMenuActions.value.length))))

function onAvatarContextmenu(event) {
  if (!openMenu(props.mine ? 'message' : 'avatar', event.clientX, event.clientY, event.currentTarget)) return
  event.preventDefault()
  event.stopPropagation()
  cancelPress()
}

function onContextShortcut(event, kind, trigger = event.currentTarget) {
  if (event.key !== 'ContextMenu' && !(event.key === 'F10' && event.shiftKey)) return
  const rect = trigger.getBoundingClientRect()
  if (openMenu(kind, rect.left, rect.bottom + 4, trigger)) {
    event.preventDefault()
    event.stopPropagation()
  }
}

function splitMentionText(text, offset) {
  return splitMessageMentions(text, props.message.mentionList, mentionDisplayText, offset)
}

// 适用文字（msgType=1 的 content）与引用正文（msgType=5 的 text 字段）；无提及返回 null 走整段插值
const rawTextBody = computed(() => (Number(props.message.msgType) === 5
  ? String(quoteData.value?.text ?? '')
  : Number(props.message.msgType) === 1
    ? mediaPreviewText(1, props.message.content, props.message.groupId ? displayNameOf : undefined)
    : ''))
// 机器人的回复逐字写出：草稿跟随更新，刚到达的整条回复从头写，历史消息直接显示。
const prefersReducedMotion = useMediaQuery('(prefers-reduced-motion: reduce)')
const { shown: shownTextBody, writing: isWriting } = useStreamedText({
  text: () => rawTextBody.value,
  live: () => Boolean(props.message.draft),
  fromStart: isBotMessage.value && (Boolean(props.message.draft) || isJustArrived(props.message)),
  reducedMotion: prefersReducedMotion
})
/** 没写完的正文里可能有半截网址，写完再解析卡片。 */
const isUnfinished = computed(() => Boolean(props.message.draft) || isWriting.value)
const catalogMusicShare = computed(() => Number(props.message.msgType) === 1 && !isUnfinished.value ? readCatalogMusicShare(rawTextBody.value) : null)

const isMarkdownText = computed(() => !isBigEmoji.value && hasChatMarkdown(shownTextBody.value))

const mentionSegments = computed(() => splitMentionText(shownTextBody.value))

/** 正文富文本切片：先拆 @提及，再将普通文字段中的 http(s) 链接转为可点击超链接。 */
const richTextSegments = computed(() => {
  const base = mentionSegments.value || [{ text: shownTextBody.value }]
  const result = []
  base.forEach((seg) => {
    if (seg.mention) {
      result.push({ type: 'mention', text: seg.text, mention: seg.mention })
      return
    }
    splitUrlSegments(seg.text).forEach((part) => result.push(part))
  })
  return result
})

const primaryLinkUrl = computed(() => {
  if (catalogMusicShare.value) return catalogMusicShare.value.url
  const type = Number(props.message.msgType)
  if ((type !== 1 && type !== 5) || isUnfinished.value) return ''
  const urls = extractUrls(rawTextBody.value)
  return urls.find((url) => resolveMusicShare(url)) || urls[0] || ''
})

const linkPreview = ref(null)
const linkFaviconFailed = ref(false)
const linkImageFailed = ref(false)
const musicShare = computed(() => resolveMusicShare(primaryLinkUrl.value, linkPreview.value?.music))
const hasStandaloneMusicCard = computed(() => Number(props.message.msgType) === 1 && musicShare.value && !mentionSegments.value
  && Boolean(catalogMusicShare.value || isStandaloneMusicShare(rawTextBody.value, primaryLinkUrl.value)))

const showRichLinkCard = computed(() => {
  const lp = linkPreview.value
  if (!lp) return false
  if (!quoteData.value && Number(props.message.msgType) !== 1) return false
  // 正在解析、成功解析、或至少带封面图/正文摘要时展示富媒体卡片；
  // 彻底解析失败且只有光秃秃域名时不再渲染丑陋空壳（气泡里已有可点链接）。
  if (lp.loading || lp.resolved || lp.image) return true
  return Boolean(lp.description && lp.siteName)
})

const linkCardMetaLabel = computed(() => {
  const lp = linkPreview.value
  if (!lp) return ''
  const domain = (lp.domain || '').replace(/^www\./i, '')
  const site = (lp.siteName || '').trim()
  if (site && domain && site.toLowerCase() !== domain.toLowerCase()) {
    return `${site} · ${domain}`
  }
  return site || domain || lp.url
})

watch(primaryLinkUrl, (url, _prev, onCleanup) => {
  linkFaviconFailed.value = false
  linkImageFailed.value = false
  if (!url) {
    linkPreview.value = null
    return
  }
  const cached = getCachedLinkPreview(url)
  linkPreview.value = cached || fallbackLinkPreview(url)
  if (cached) return
  let active = true
  onCleanup(() => { active = false })
  loadLinkPreview(url).then((meta) => {
    if (active && meta) linkPreview.value = meta
  })
}, { immediate: true })

function onLinkCardClick(event) {
  if (selectedTextWithinRow()) {
    event.preventDefault()
  }
}

function mentionDisplayText(mention, matched) {
  return displayedMention(mention, matched, im.groupMembers[props.message.groupId], remarkStore)
}

/** 提及本人（含 @所有人 哨兵 -1）→ 强高亮 */
function isMentionMe(mention) {
  return Number(mention?.userId) === -1
    || (props.currentUserId != null && String(mention?.userId) === String(props.currentUserId))
}

/** 引用的原消息媒体（本地消息列表解析；语音/原消息不在列表时为 null 走占位文案） */
const quoteParts = computed(() => splitFaces(quoteData.value?.quoteText || ''))
const quotedMedia = computed(() => quoteData.value?.media)

/** 引用卡缩略图：引用的多半是聊天图片，同样走小图（内置表情包/非 statics 原样） */
const quotedThumbSrc = computed(() => {
  const url = quotedMedia.value?.url || ''
  return chatPreview(url, 's')
})

function parseTime(value) {
  if (!value) return null
  const date = new Date(String(value).replace(' ', 'T'))
  return Number.isNaN(date.getTime()) ? null : date
}

function formatMessageTime(value, precise = false) {
  const date = parseTime(value)
  if (!date) return ''
  const pad = (value) => String(value).padStart(2, '0')
  const time = `${pad(date.getHours())}:${pad(date.getMinutes())}`
  if (!precise && date.toDateString() === new Date().toDateString()) return time
  const day = `${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
  return `${day} ${time}${precise ? `:${pad(date.getSeconds())}` : ''}`
}

const formattedTime = computed(() => formatMessageTime(props.message.sendTime))
const hoverTime = computed(() => formatMessageTime(subject.value.sendTime, true))

const federationPending = computed(() => statusMessage.value.federationStatus === 'pending')
const federationRejected = computed(() => statusMessage.value.federationStatus === 'rejected')
const federationConfirmed = computed(() => statusMessage.value.federationStatus === 'confirmed')
const federationLocal = computed(() => {
  const list = stackMessages.value
  if (!list) return statusMessage.value.federationStatus === 'local' && '仅本站可见'
  const local = list.filter((item) => item.federationStatus === 'local').length
  return local === list.length ? '仅本站可见' : local > 0 && '部分内容仅本站可见'
})
const statusText = computed(() => {
  const msg = statusMessage.value
  if (stackItems.value) {
    // 叠图：汇总各张进度，失败/发送中给出张数
    const list = stackMessages.value
    const failed = list.filter((item) => item.failed).length
    if (failed) return `${failed} 项发送失败`
    const uploading = list.filter((item) => item.pending).length
    if (uploading) return `发送中 ${list.length - uploading}/${list.length}`
  }
  if (msg.pending) return msg.uploading ? '上传中' : '等待送达'
  if (msg.failed) return msg.retryError || '发送失败'
  if (federationPending.value) return '等待归属站确认'
  if (federationRejected.value) return '归属站拒绝了这条消息，其他人看不到'
  if (federationConfirmed.value) return '跨站已确认'
  if (Number(msg.status) >= 2) return '已读'
  if (Number(msg.status) >= 1) return '已送达'
  return '未读'
})
const statusClass = computed(() => statusMessage.value.failed || federationRejected.value ? 'failed' : Number(statusMessage.value.status) >= 2 ? 'read' : 'normal')
// 单图失败由图上遮罩的"重发"处理；叠图里遮罩只盖当前这张，所以状态行额外给"全部重试"
const canRetryInline = computed(() => Boolean(stackItems.value) || statusMessage.value.gallerySize > 1
  || [1, 3, 5, FILE_MESSAGE_TYPE].includes(Number(statusMessage.value.msgType)))

const isAttachment = computed(() => Number(subject.value.msgType) === FILE_MESSAGE_TYPE)
const attachment = computed(() => parseAttachmentContent(subject.value))
const downloadingAttachment = ref(false)
const canDownloadAttachment = computed(() => Boolean(attachment.value?.attachmentId && !subject.value.pending && !subject.value.failed))

const previewable = computed(() => Boolean(previewKind(attachment.value?.name, true)))
const fileDialog = ref('')
const saveError = ref('')
watch(() => attachment.value?.attachmentId, () => { fileDialog.value = ''; saveError.value = '' })
function requestDownload(event) {
  if (warnBeforeDownload(attachment.value?.name)) fileDialog.value = 'warning'
  else downloadAttachment(event)
}

async function downloadAttachment(event) {
  if (!canDownloadAttachment.value || downloadingAttachment.value) return
  saveError.value = ''
  fileDialog.value = ''
  const { attachmentId, name, size } = attachment.value
  const account = getToken()
  const clickedDocument = event.currentTarget.ownerDocument
  downloadingAttachment.value = true
  try {
    const file = await downloadImAttachment(attachmentId)
    if (file.size !== size || account !== getToken()) throw new Error('附件大小或登录状态已变化，请重试')
    const album = /\.(?:jpe?g|png|gif|bmp|webp|avif|heic|heif|mp4|m4v|mov|webm|mkv|3gp|avi|mpeg|ogv|apng)$/i.test(name)
    const message = await saveLocal(file, name, account, clickedDocument, album, /\.(?:mp3|wav|oga|ogg|opus|m4a|amr|flac|aac)$/i.test(name))
    if (inApp) emit('notice', { message })
  } catch (error) {
    if (inApp && attachment.value?.attachmentId === attachmentId && account === getToken()) {
      saveError.value = error?.message || '请检查存储空间和文件访问权限后重试。'
      fileDialog.value = warnBeforeDownload(name) || !previewable.value ? 'warning' : 'preview'
    } else {
      emit('notice', new Error(error?.message || '下载失败，请稍后重试'))
    }
  } finally {
    downloadingAttachment.value = false
  }
}

// ---- 图片 ----
const media = computed(() => parseMediaContent(subject.value))
const menuItems = computed(() => galleryItems(media.value))
const menuIndex = ref(-1)
const isGallery = computed(() => menuItems.value.length > 1)
const menuMedia = computed(() => isGallery.value ? menuItems.value[menuIndex.value] : menuItems.value[0] || media.value)
const galleryImages = computed(() => media.value?.items
  ? media.value.items.filter((item) => item.kind === 'image')
  : media.value?.images || [])
const displayMediaItems = computed(() => media.value?.items?.filter((item) => !item.emoji) || [])
const isVideoGallery = computed(() => displayMediaItems.value.length > 1
  && displayMediaItems.value.some((item) => item.kind === 'video'))
const failedGalleryVideos = ref(new Set())
const allMediaItems = computed(() => {
  if (galleryImages.value.length) return galleryImages.value
  return media.value?.kind === 'image' && media.value.url ? [media.value] : []
})
const loadedGalleryDims = ref({})
const imageFailed = ref(false)
const imagePreview = ref(false)
// 内置表情包（/file/statics/stickers/）：方形大表情，去掉圆角与高度裁切，按表情尺寸展示
const isSticker = computed(() => media.value?.kind === 'image'
  && (media.value.sticker || /\/stickers\//.test(subject.value.localPreview || media.value.url || '')))
const isInlineEmoji = computed(() => !props.message.localPreview && isInlineEmojiMedia(media.value))
const isSmallEmojiGallery = computed(() => {
  if (galleryImages.value.length < 2) return false
  if (isInlineEmojiGallery(galleryImages.value, media.value)) return true
  if (media.value?.caption) return false
  const dims = loadedGalleryDims.value
  return galleryImages.value.every((_, index) => dims[index] && isSmallEmojiDimensions(dims[index].width, dims[index].height))
})
const hasMixedPhotoAndEmoji = computed(() => allMediaItems.value.length > 1
  && allMediaItems.value.some((item) => item?.emoji === true)
  && allMediaItems.value.some((item) => item?.emoji !== true))
const displayGalleryImages = computed(() => hasMixedPhotoAndEmoji.value
  ? allMediaItems.value.filter((item) => item?.emoji !== true)
  : galleryImages.value)
// 单条消息里的图集与同批次多条消息共用叠图展示
const galleryActive = ref(0)
const galleryExpanded = ref(false)
const galleryStack = computed(() => displayGalleryImages.value.map((item, index) => {
  const position = menuItems.value.indexOf(item)
  return {
    key: `${index}:${item.url}`, src: item.url, thumb: chatPreview(item.url), alt: item.alt,
    width: item.width, height: item.height, status: 'ok', mediaIndex: position < 0 ? index : position
  }
}))
function revealGalleryItem(mediaIndex) {
  const index = galleryStack.value.findIndex((item) => item.mediaIndex === mediaIndex)
  if (index >= 0) galleryActive.value = index
}
const inlineEmojiItems = computed(() => {
  const flagged = allMediaItems.value.filter((item) => item?.emoji === true)
  if (flagged.length || media.value?.items) return flagged
  if (isSmallEmojiGallery.value) return galleryImages.value
  if (isInlineEmoji.value && media.value?.url) return [media.value]
  return []
})
const isInlineEmojiBubble = computed(() => media.value?.kind === 'image'
  && !hasMixedPhotoAndEmoji.value && (isSmallEmojiGallery.value || isInlineEmoji.value))
const hasMediaCaption = computed(() => Boolean(String(media.value?.caption || '').trim()))
const captionRuns = computed(() => {
  const caption = String(media.value?.caption || '')
  if (!caption) return { hasInlineEmojis: false, runs: [] }
  const parsed = parseInlineEmojiCaption(caption, inlineEmojiItems.value)
  const runs = []
  parsed.segments.forEach((segment) => {
    if (segment.emoji) {
      const index = menuItems.value.indexOf(segment.emoji)
      runs.push({ type: 'emoji', emoji: segment.emoji, mediaIndex: index >= 0 ? index : undefined })
      return
    }
    const mentionParts = splitMentionText(segment.text, segment.start)
    if (mentionParts) {
      mentionParts.forEach((part) => {
        runs.push(part.mention ? { type: 'mention', text: part.text, mention: part.mention } : { type: 'text', text: part.text })
      })
    } else if (segment.text) {
      runs.push({ type: 'text', text: segment.text })
    }
  })
  return { hasInlineEmojis: parsed.matched, runs }
})
const primaryImageItem = computed(() => (hasMixedPhotoAndEmoji.value ? displayGalleryImages.value[0] : media.value))
const photoSize = ref(null)
const photo = computed(() => chatImageLayout(primaryImageItem.value, photoSize.value))
const imageWrapStyle = computed(() => {
  if (!isSticker.value) return photo.value.style
  const item = primaryImageItem.value
  const width = Number(item?.width || 0)
  const height = Number(item?.height || 0)
  if (width < 16 || height < 16) return undefined
  return width < 120 ? { maxWidth: `${width}px` } : undefined
})
function inlineEmojiStyle(item) {
  const width = Number(item?.width || 0)
  const height = Number(item?.height || 0)
  const size = width >= 16 && height >= 16 ? Math.min(24, Math.max(20, Math.max(width, height))) : 24
  return { width: `${size}px`, height: `${size}px` }
}
function onGalleryImageLoad(index, event) {
  const img = event?.target
  const width = Number(img?.naturalWidth || 0)
  const height = Number(img?.naturalHeight || 0)
  if (width > 0 && height > 0) {
    loadedGalleryDims.value = { ...loadedGalleryDims.value, [index]: { width, height } }
  }
}
// 上传阶段用本地 objectURL 预览，上传完成后切换到经网关的远端地址
const imageSrc = computed(() => subject.value.localPreview || primaryImageItem.value?.url || '')
watch(imageSrc, () => { photoSize.value = null })
watch(() => subject.value.msgId, () => { imageFailed.value = false; loadedGalleryDims.value = {}; galleryActive.value = 0; galleryExpanded.value = false })

// 预览失败只显示占位，保留点击查看原图的入口。
const imageThumbSrc = computed(() => isSticker.value ? emojiPreview(imageSrc.value) : chatPreview(imageSrc.value))
function onImageError() {
  imageFailed.value = true
}

// ---- 视频消息（msgType=6）：与图片同策略，本地上屏 objectURL、送达后切远端地址 ----
const videoFailed = ref(false)
const videoSrc = computed(() => props.message.localPreview || media.value?.url || '')
watch(videoSrc, () => { videoFailed.value = false })
watch(() => subject.value.msgId, () => { failedGalleryVideos.value = new Set() })

// ---- 收藏为自定义表情（灯箱内操作，存本设备 localStorage） ----
// 用消息 content 里的原始相对路径（media.url 已带 /screen-api 前缀，不适合入库收藏）
const collectableUrl = computed(() => {
  if (!imagePreview.value && menuMedia.value?.kind !== 'image') return ''
  if (imagePreview.value && stackItems.value && Number(subject.value.msgType) === 6) return ''
  try {
    const content = JSON.parse(subject.value.content || '')
    const selected = imagePreview.value && !stackItems.value
      ? allMediaItems.value[lightboxIdx.value]?.rawUrl || content?.images?.[lightboxIdx.value]?.url
      : menuMedia.value?.rawUrl
    const url = String(selected || content?.url || '')
    return props.senderDomain && !url.startsWith('/file/statics/') ? '' : url
  } catch {
    return ''
  }
})
const collected = ref(false)
const collecting = ref(false)
watch([imagePreview, collectableUrl], () => { collected.value = false })

async function collectSticker() {
  const url = collectableUrl.value
  if (collected.value || collecting.value || !url) return
  collecting.value = true
  try {
    const result = await saveCustomSticker(url)
    if (result === 'saved' && url === collectableUrl.value) collected.value = true
  } finally {
    collecting.value = false
  }
}

// ---- 消息操作和他人头像操作 ----
const REVOKE_WINDOW_MS = 2 * 60 * 1000
const menuKind = ref('')
const menuElement = ref(null)
const menuPosition = shallowRef({})
const rootEl = ref(null)
const menuOpenedAt = ref(0)
let menuTrigger = null
let menuSelection = ''
let stopPressTimer = null
let pressOrigin = null
let avatarLongPress = false
let suppressPressClick = false

/** 撤回窗口：本人消息且发送未超 2 分钟（服务端最终裁决） */
function canRevokeMessage(msg) {
  return props.mine && Boolean(msg.msgId) && !props.archived && !['pending', 'rejected'].includes(msg.federationStatus)
    && menuOpenedAt.value - parseTime(msg.sendTime)?.getTime() <= REVOKE_WINDOW_MS
}
const canRevoke = computed(() => canRevokeMessage(subject.value))
const canDelete = computed(() => Boolean(subject.value.msgId))
const deleteAction = computed(() => ({
  key: 'delete',
  label: stackMessages.value ? (Number(subject.value.msgType) === 6 ? '仅为我删除这个视频' : '仅为我删除这张图片')
    : isGallery.value ? '删除整条消息' : '删除'
}))
/** 叠图整组撤回：每张是独立消息，需全部在窗口内（否则只能逐张撤回，避免撤到一半） */
const canRevokeAll = computed(() => Boolean(stackMessages.value)
  && stackMessages.value.every((msg) => canRevokeMessage(msg)))

const messageMenuActions = computed(() => {
  if (isRevoked.value || isPatRow.value || isGroupNotice.value) {
    return canDelete.value ? [deleteAction.value] : []
  }
  const type = Number(subject.value.msgType)
  const actions = []
  if (!props.archived && subject.value.msgId && !['pending', 'rejected'].includes(subject.value.federationStatus)
      && [1, 2, 3, 5, 6, 7, FILE_MESSAGE_TYPE, 10, 11].includes(type)) actions.push({ key: 'quote', label: '引用' })
  // 任务、投票的管理操作仍由卡片详情处理，机器人卡片不能编辑、复制或撤回。
  if (type === 10 || type === 11 || subject.value.federationCard) return actions
  if (canReact.value) actions.push({ key: 'react', label: '添加回应' })
  if (canEditFederated.value) actions.push({ key: 'edit', label: '编辑消息' })
  if (type === 1 || type === 5) {
    actions.push({ key: 'copy', label: '复制' })
    if (!hasStandaloneMusicCard.value) actions.push({ key: 'select', label: '选择文字' })
    if (musicShare.value) actions.push({ key: 'open-music-source', label: '打开原链接' })
  }
  if (menuMedia.value?.url && subject.value.msgId) actions.push({ key: 'save-media', label: inApp ? '保存到本地' : '下载原件' })
  if (canDownloadAttachment.value) actions.push({ key: 'save-file', label: inApp ? '保存文件' : '下载文件' })
  if (menuMedia.value?.kind === 'image' && menuMedia.value.url) actions.push({ key: 'copy-image', label: '复制图片' })
  const id = subject.value.msgId
  if (id && [1, 2, 3, 5, 6, 7, FILE_MESSAGE_TYPE].includes(type)) actions.push({ key: 'favorite', label: isGallery.value ? '收藏整条消息' : '收藏' })
  if (id && props.canPin) {
    const pinned = props.pinnedMessageIds?.has(String(id)) ?? props.pinned
    actions.push(pinned ? { key: 'unpin', label: '取消置顶' } : { key: 'pin', label: isGallery.value ? '置顶整条消息' : '置顶到群' })
  }
  if (menuMedia.value?.kind === 'image' && collectableUrl.value && !isSticker.value) actions.push({ key: 'collect', label: '收藏表情' })
  // 语音的输出线路：默认外放，可切到听筒（与微信长按菜单一致），只显示要切换过去的那一项。
  if (canRouteVoice.value) actions.push({ key: 'earpiece', label: voicePlayback.earpiece ? '免提播放' : '听筒播放' })
  if (canRevoke.value) actions.push({ key: 'revoke', label: stackMessages.value
    ? (type === 6 ? '撤回这个视频' : '撤回这张') : isGallery.value ? '撤回整条消息' : '撤回' })
  if (canRevokeAll.value) actions.push({ key: 'revoke-all', label: `撤回全部 ${stackMessages.value.length} 张` })
  if (canDelete.value) actions.push(deleteAction.value)
  return actions
})
const actionIcons = {
  quote: 'message', react: 'smile', edit: 'edit', copy: 'copy', select: 'check-circle',
  'save-file': 'download', 'save-media': 'download', 'open-music-source': 'link', 'copy-image': 'image', favorite: 'bookmark', pin: 'pin',
  unpin: 'pin', collect: 'heart', earpiece: 'voice-circle', revoke: 'arrow-left',
  'revoke-all': 'arrow-left', delete: 'trash'
}
const menuActions = computed(() => menuKind.value === 'avatar' ? avatarMenuActions.value : messageMenuActions.value)

function openMenu(kind, x, y, trigger, target = trigger) {
  if (!props.popupEnabled) return false
  // 展开的叠图每格有独立消息。旧图集只能在共同的消息内定位一项。
  const stackIndex = Number(target?.closest('[data-stack-index]')?.dataset.stackIndex)
  if (stackMessages.value?.[stackIndex]) stackActive.value = stackIndex
  menuIndex.value = Number(target?.closest('[data-media-index]')?.dataset.mediaIndex ?? -1)
  menuOpenedAt.value = Date.now()
  const actions = kind === 'avatar' ? avatarMenuActions.value : messageMenuActions.value
  if (!actions.length) return false

  menuKind.value = kind
  menuTrigger = trigger
  menuSelection = kind === 'message' ? selectedTextWithinRow() : ''
  const surface = props.overlayTarget
  const rect = surface?.getBoundingClientRect()
  const anchor = rect?.width && rect?.height ? {
    '--im-menu-x': `${(x - rect.left) * surface.clientWidth / rect.width}px`,
    '--im-menu-y': `${(y - rect.top) * surface.clientHeight / rect.height}px`
  } : { left: `${x}px`, top: `${y}px` }
  menuPosition.value = anchor
  nextTick(() => {
    const element = menuElement.value
    if (!element || props.overlayTarget !== surface || menuPosition.value !== anchor) return
    const { clientWidth, clientHeight } = element.ownerDocument.documentElement
    menuPosition.value = surface ? {
      ...anchor,
      '--im-menu-width': `${element.offsetWidth}px`,
      '--im-menu-height': `${element.offsetHeight}px`
    } : {
      left: `${Math.max(8, Math.min(x, clientWidth - element.offsetWidth - 8))}px`,
      top: `${Math.max(8, Math.min(y, clientHeight - element.offsetHeight - 8))}px`
    }
    element.querySelector('button')?.focus({ preventScroll: true })
  })
  return true
}

function closeMenu(restoreFocus = false) {
  const trigger = menuTrigger
  menuKind.value = ''
  menuTrigger = null
  if (restoreFocus && trigger?.isConnected) trigger.focus({ preventScroll: true })
}

function cancelPress() {
  stopPressTimer?.()
  stopPressTimer = null
  pressOrigin = null
}

const MESSAGE_BODY_SELECTOR = [
  '.message-row__bubble', '.message-row__link-card', '.message-row__imagewrap', '.message-row__videowrap', '.message-row__voice',
  '.message-row__gallery', '.message-row__file', '.message-row__game-card', '.message-row__collab-card',
  '.federation-card-host', '.federation-card', '.message-row__revoked', '.chat-music-card'
].join(', ')
/** 文字/引用气泡（菜单"选择文字"作用对象） */
const TEXT_BUBBLE_SELECTOR = '.message-row__bubble'

function messageMenuTrigger(target) {
  return target.closest('button, [tabindex="0"]') || rootEl.value?.querySelector('button.message-row__avatar')
}

function guardMusicCardClick(event) {
  if (menuKind.value !== 'message') return
  event.preventDefault()
  event.stopPropagation()
}

function onContextmenu(event) {
  const textBubble = event.target.closest?.(TEXT_BUBBLE_SELECTOR)
  if (textBubble && (selectable.value || (!props.overlayTarget && selectedTextWithinRow()))) return
  if (menuKind.value && event.pointerType === 'touch') {
    event.preventDefault()
    return
  }
  if (!event.target.closest?.(MESSAGE_BODY_SELECTOR)) return
  if (!openMenu('message', event.clientX, event.clientY, messageMenuTrigger(event.target), event.target)) return
  event.preventDefault()
  suppressPressClick = Boolean(pressOrigin)
  cancelPress()
}

function guardPressClick(event) {
  if (!suppressPressClick || !event.detail) return
  suppressPressClick = false
  event.preventDefault()
  event.stopPropagation()
}

function onPointerdown(event) {
  cancelPress()
  suppressPressClick = false
  avatarLongPress = false
  if (event.pointerType === 'mouse' || !props.popupEnabled) return
  // 选择文字模式中让位给系统选择手柄：不再起长按菜单计时器（触屏长按调手柄会误弹自定义菜单）
  if (selectable.value) return
  const avatar = event.target.closest?.('.message-row__avatar')
  if (!avatar && !event.target.closest?.(MESSAGE_BODY_SELECTOR)) return
  pressOrigin = { x: event.clientX, y: event.clientY }
  const view = rootEl.value?.ownerDocument.defaultView || window
  const timer = view.setTimeout(() => {
    const opened = openMenu(avatar && !props.mine ? 'avatar' : 'message', event.clientX, event.clientY + 6,
      avatar || messageMenuTrigger(event.target), event.target)
    suppressPressClick = opened
    avatarLongPress = Boolean(avatar && opened)
  }, 450)
  stopPressTimer = () => view.clearTimeout(timer)
}

function onPointermove(event) {
  if (!pressOrigin) return
  if (Math.hypot(event.clientX - pressOrigin.x, event.clientY - pressOrigin.y) > 10) cancelPress()
}

function onOutsidePointerdown(event) {
  if (menuKind.value && !menuElement.value?.contains(event.target)) closeMenu()
}

function onMenuNavigation(event) {
  if (event.key === 'Tab') {
    closeMenu(true)
    return
  }
  if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return
  event.preventDefault()
  const buttons = [...menuElement.value.querySelectorAll('button')]
  const current = buttons.indexOf(event.target)
  const step = event.key === 'ArrowDown' ? 1 : -1
  const target = event.key === 'Home' ? 0 : event.key === 'End' ? buttons.length - 1
    : (current + step + buttons.length) % buttons.length
  buttons[target]?.focus({ preventScroll: true })
}

function onMenuAction(key) {
  const trigger = menuTrigger
  closeMenu(true)
  if (key === 'mention') emit('mention', props.message)
  if (key === 'pat') emit('pat', props.message)
  if (key === 'message-federated') emit('message-federated', props.senderAddress || props.message.senderFederationId)
  if (key === 'profile') {
    const rect = trigger?.getBoundingClientRect?.()
    emit('peer', props.message.senderId, {
      clientX: rect ? rect.left + rect.width / 2 : window.innerWidth / 2,
      clientY: rect ? rect.bottom + 4 : 120,
      currentTarget: trigger
    })
  }
  if (key === 'quote') emit('quote', subject.value, menuIndex.value)
  if (key === 'open-music-source' && musicShare.value) {
    const view = trigger?.ownerDocument.defaultView || window
    view.open(primaryLinkUrl.value, '_blank', 'noopener,noreferrer')
  }
  if (key === 'react') federatedActions.value?.openReaction()
  if (key === 'edit') federatedActions.value?.openEdit()
  if (key === 'favorite' || key === 'pin' || key === 'unpin') emit(key, subject.value)
  if (key === 'revoke') emit('revoke', subject.value)
  if (key === 'revoke-all') stackMessages.value?.forEach((msg) => emit('revoke', msg))
  if (key === 'delete') emit('delete-message', subject.value)
  if (key === 'copy') {
    // 用户已经拖选片段时只复制选区；否则保持“引用消息复制正文、普通消息复制全文”。
    const text = selectedTextWithinRow() || menuSelection
      || (quoteData.value ? quoteData.value.text : String(props.message.content || ''))
    copyText(text).then((copied) => emit('notice', copied
      ? { message: '已复制', tone: 'success' }
      : { message: '复制失败，请选中文字后使用浏览器的复制功能' }))
  }
  if (key === 'collect') collectFromMenu()
  if (key === 'save-file') requestDownload({ currentTarget: rootEl.value })
  if (key === 'save-media') {
    const item = { ...menuMedia.value, message: subject.value, index: Math.max(0, menuIndex.value) }
    saveMedia(item, rootEl.value.ownerDocument).then(message => emit('notice', { message }), error => emit('notice', error))
  }
  if (key === 'copy-image') copyImageToClipboard()
  if (key === 'select') enableSelect()
  if (key === 'earpiece') switchVoiceRoute()
}

// ---- 自选文字复制（微信"选词"）：菜单"选择文字"开放该气泡的原生文本选择 ----
// 触屏出系统选择手柄、桌面直接拖选；预选全文，用户缩到想要的片段后用系统"拷贝"/Ctrl+C 复制
const selectable = ref(false)

/** 当前浏览器选区属于本条消息时返回选中文字，用于阻止引用跳转并支持局部复制。 */
function selectedTextWithinRow() {
  const selection = rootEl.value?.ownerDocument.getSelection()
  if (!selection || selection.isCollapsed || !selection.rangeCount || !rootEl.value) return ''
  const range = selection.getRangeAt(0)
  if (!rootEl.value.contains(range.commonAncestorContainer)) return ''
  return selection.toString()
}

function onQuotedClick() {
  // 鼠标拖选引用片段后会继续触发 click；有选区时保留选区，不抢去跳原消息。
  if (selectedTextWithinRow()) return
  emit('jump', quoteData.value?.quoteId, { mediaIndex: galleryQuoteIndex(quoteData.value?.quoteText) })
}

async function copySelection() {
  const text = selectedTextWithinRow()
  if (!text) return
  const copied = await copyText(text)
  if (copied && text === selectedTextWithinRow()) rootEl.value?.ownerDocument.getSelection()?.removeAllRanges()
  emit('notice', copied ? { message: '已复制', tone: 'success' } : { message: '复制失败，请使用系统复制功能' })
}

async function enableSelect() {
  selectable.value = true
  await nextTick()
  const bubble = rootEl.value?.querySelector(TEXT_BUBBLE_SELECTOR)
  if (!bubble) return
  const range = bubble.ownerDocument.createRange()
  range.selectNodeContents(bubble)
  const selection = bubble.ownerDocument.getSelection()
  selection?.removeAllRanges()
  selection?.addRange(range)
}

/** 选区塌陷（点了气泡内空白/复制完成）或移出本行 → 退出选择模式，恢复长按菜单 */
function onSelectionchange() {
  if (!selectable.value) return
  const selection = rootEl.value?.ownerDocument.getSelection()
  if (!selection || selection.isCollapsed || !rootEl.value?.contains(selection.anchorNode)) {
    selectable.value = false
  }
}

/** 菜单里的"收藏表情"：与灯箱同一条收藏链路，结果经 notice 条反馈 */
async function collectFromMenu() {
  if (!collectableUrl.value) return
  const result = await saveCustomSticker(collectableUrl.value)
  emit('notice', result === 'saved'
    ? { message: '已收藏到表情', tone: 'success' }
    : { message: '收藏失败，请稍后重试' })
}

async function copyImageToClipboard() {
  try {
    await copyOriginal(menuMedia.value.url)
    emit('notice', { message: '已复制原图', tone: 'success' })
  } catch {
    emit('notice', { message: '原图复制失败，请稍后重试' })
  }
}

// 全局监听只在本气泡有菜单/选字/预览激活时挂载：原先每个气泡常驻 3 个 document/window 监听，
// 长会话几百条消息时每次点击、每次选区变化都要跑几百个回调（这些回调在非激活态本就直接返回）
const needsGlobalListeners = computed(() =>
  Boolean(menuKind.value) || selectable.value || imagePreview.value)
let listenerDocument = null
function bindGlobalListeners(on) {
  if (on === Boolean(listenerDocument)) return
  const doc = on ? rootEl.value?.ownerDocument : listenerDocument
  if (!doc) return
  listenerDocument = on ? doc : null
  const method = on ? 'addEventListener' : 'removeEventListener'
  doc[method]('pointerdown', onOutsidePointerdown, true)
  doc[method]('selectionchange', onSelectionchange)
  doc.defaultView?.[method]('keydown', onKeydown)
}
watch(needsGlobalListeners, bindGlobalListeners)
watch(() => props.popupEnabled, (enabled) => {
  if (!enabled) {
    cancelPress()
    dismissOverlays()
  }
})
watch(() => props.overlayTarget, () => {
  cancelPress()
  dismissOverlays()
})
onBeforeUnmount(() => {
  bindGlobalListeners(false)
  cancelPress()
})

function onKeydown(event) {
  if (event.key !== 'Escape' || event.defaultPrevented) return
  if (menuKind.value) event.preventDefault()
  dismissOverlays(true)
}

function dismissOverlays(restoreFocus = false) {
  imagePreview.value = false
  closeMenu(restoreFocus)
  if (selectable.value) {
    rootEl.value?.ownerDocument.getSelection()?.removeAllRanges()
    selectable.value = false
  }
}

// ---- 纯 emoji 文字：本地短表情微信式放大展示；跨站远端小表情保留常规气泡，避免被放大成大表情 ----
const EMOJI_ONLY_PATTERN = /^(?:\p{Extended_Pictographic}|\uFE0F|\u200D|\p{Emoji_Modifier})+$/u
const isBigEmoji = computed(() => (Number(props.message.msgType) === 1 && Boolean(faceByToken(shownTextBody.value))) || (!props.senderDomain
  && Number(props.message.msgType) === 1
  && (props.message.content || '').length > 0
  && (props.message.content || '').length <= 12
  && EMOJI_ONLY_PATTERN.test(props.message.content)
  && emojiClusterCount(props.message.content) <= 3))

// ---- 语音：播放状态收在全局 voicePlayback（同一时刻只出一条声） ----
const voiceKey = computed(() => props.rowKey || (props.message.clientMsgId
  ? `client:${props.message.senderId}:${props.message.clientMsgId}` : `message:${props.message.msgId ?? ''}`))
const playing = computed(() => voicePlayback.playing && voicePlayback.current === voiceKey.value)
const voiceFailed = computed(() => voicePlayback.failed.has(voiceKey.value))
const voiceSeconds = computed(() => media.value?.duration || Math.round(voicePlayback.durations.get(voiceKey.value)) || 0)
const voiceUnheard = computed(() => !props.mine && voicePlayback.isUnheard(props.message, props.currentUserId))
const voiceLabel = computed(() => `${playing.value ? '暂停语音' : '播放语音'}${voiceUnheard.value ? '，未播放' : ''}`)
const voiceBubbleWidth = computed(() => `${Math.min(260, Math.max(128, 128 + Math.min(60, voiceSeconds.value) * 2.2))}px`)
const transcribeText = ref('')
const transcribeError = ref('')
const transcribeState = ref('idle')
const canTranscribe = computed(() => Boolean(media.value?.url && props.message?.msgId && !(props.message.pending && props.message.uploading)))
// 跨站语音带着发送站给的转写或说明，直接展示，不再调用本站转写。
const providedTranscript = computed(() => String(media.value?.caption || '').trim())

async function transcribeVoice() {
  if (transcribeText.value) {
    transcribeText.value = ''
    return
  }
  if (!canTranscribe.value || transcribeState.value === 'loading') return
  if (providedTranscript.value) {
    transcribeText.value = providedTranscript.value
    transcribeState.value = 'ready'
    return
  }
  transcribeState.value = 'loading'
  transcribeError.value = ''
  try {
    const groupQuery = props.message?.groupId ? `?groupId=${encodeURIComponent(props.message.groupId)}` : ''
    const result = await authApi.post(`/api/im/messages/${encodeURIComponent(props.message.msgId)}/transcription${groupQuery}`)
    const text = String(result?.text || '').trim()
    if (!text) throw new Error('未识别到清晰语音')
    transcribeText.value = text
    transcribeState.value = 'ready'
  } catch (error) {
    transcribeState.value = 'error'
    transcribeError.value = error?.message || '语音转文字失败，请稍后重试'
  }
}

// 听筒播放只对触屏有意义（把手机贴到耳边听），且需要浏览器支持同页 WebRTC 回环。
const touchInput = useMediaQuery('(pointer: coarse)')
const canRouteVoice = computed(() => touchInput.value && voicePlayback.earpieceSupported &&
  parseMediaContent(subject.value)?.kind === 'voice')

// Kizuna 的媒体项没有时长，跨站语音到达时先读一次元数据，气泡才能显示秒数。
watch(() => media.value?.kind === 'voice' && Boolean(media.value.url) && !media.value.duration, (missing) => {
  if (missing) voicePlayback.probe(voiceKey.value, media.value.url)
}, { immediate: true })

/** 交给播放器的一条语音；next 指向紧挨着的下一条，用于播完自动连播。 */
function voiceEntry(message) {
  const target = message || props.message
  const targetMedia = message ? parseMediaContent(message) : media.value
  if (targetMedia?.kind !== 'voice' || !targetMedia.url || target.failed) return null
  const key = message && message !== props.message
    ? (message.clientMsgId ? `client:${message.senderId}:${message.clientMsgId}` : `message:${message.msgId ?? ''}`)
    : voiceKey.value
  return {
    key, url: targetMedia.url, message: target, accountId: props.currentUserId,
    next: () => {
      const following = props.nextVoiceMessage?.(target)
      return following ? voiceEntry(following) : null
    }
  }
}

async function toggleVoice() {
  if (!media.value?.url) return
  // 听筒回环建不起来时播放器已退回外放，这里只告知一声。
  const result = await voicePlayback.toggle(voiceEntry())
  if (result?.degraded) emit('notice', { message: '当前设备无法使用听筒播放，已切换为免提' })
}

async function switchVoiceRoute() {
  const next = !voicePlayback.earpiece
  const result = await voicePlayback.setEarpiece(next)
  if (result?.degraded) emit('notice', { message: '当前设备无法使用听筒播放，已切换为免提' })
  else emit('notice', { message: next ? '已切换为听筒播放' : '已切换为免提播放', tone: 'success' })
}
</script>

<style scoped>
.message-row {
  --message-rise: 4px;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 8px;
  padding: 7px clamp(12px, 2.1vw, 26px);
}
.message-row.is-mine { --message-rise: 2px; }
.message-row[data-animate-in] {
  animation: chat-message-enter 200ms var(--motion-ease) backwards;
}

@keyframes chat-message-enter {
  from { opacity: .64; translate: 0 var(--message-rise); }
}

@keyframes chat-message-fade {
  from { opacity: .64; }
}
/* 非文字区域仍压制系统原生长按呼出，交给消息/头像自定义菜单。 */
.message-row, .message-row * { -webkit-user-select:none;user-select:none;-webkit-touch-callout:none; }
/* 鼠标可直接拖选，触屏从长按菜单进入选择模式。 */
.message-row__bubble, .message-row__bubble *,
.federation-card-host, .federation-card { -webkit-user-select:text;user-select:text;-webkit-touch-callout:default; }
/* 气泡内选中态用浓朱砂反白，深浅气泡与明暗主题都保持水墨色域和清晰对比。 */
.message-row__bubble::selection,
.message-row__bubble *::selection { background:var(--screen-selection-strong,rgba(179,52,42,.82));color:var(--screen-text-on-primary); }
.message-row__revoked { justify-self:center;padding:3px 10px;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border-radius:999px;font-size:10px; }
.message-row__reedit { margin-left:var(--screen-space-xs);padding:var(--screen-space-xs);border:0;border-radius:var(--screen-radius-xs);color:var(--screen-color-primary);background:none;font-size:var(--screen-font-xs);font-weight:600;cursor:pointer; }
.message-row__reedit:hover { text-decoration:underline; }
.message-row__reedit:focus-visible { outline:2px solid var(--screen-border-focus); }
@media (pointer:coarse) { .message-row__reedit { padding:8px 5px; } }
/* 拍一拍提示行：同撤回行的居中灰样式，字号稍大 */
.message-row__pat { font-size:11px; }
/* 群动态系统提醒（公告/昵称/成员变动/管理）：居中温和胶囊，支持长摘要换行 */
.message-row__notice { max-width:min(84%,460px);padding:4px 12px;border-radius:10px;font-size:11px;line-height:1.5;text-align:center;overflow-wrap:anywhere; }

/* 游戏对局邀请卡片（msgType=7）：横条卡片，点击整卡进入对局房间 */
@media (any-pointer: coarse) {
  .message-row__bubble:not(.is-selectable), .message-row__bubble:not(.is-selectable) * {
    -webkit-touch-callout:none; -webkit-user-select:none; user-select:none;
  }
}
.message-row__game-card { display:flex;width:min(280px,100%);min-height:56px;padding:9px 11px;align-items:center;gap:10px;color:var(--screen-text-primary);background:var(--screen-bg-wash);border:1px solid var(--screen-border-hairline);border-radius:11px;cursor:pointer;text-align:left; }
/* 群协作卡片（任务/投票，2026-12-09）：竖排卡片，头部可点开详情 */
.message-row__collab-card { display:flex;width:min(300px,100%);flex-direction:column;gap:7px;padding:10px 12px;background:var(--screen-bg-wash);border:1px solid var(--screen-border-hairline);border-radius:11px; }
.message-row__collab-card header { display:flex;align-items:center;gap:7px;min-width:0;cursor:pointer; }
.message-row__collab-icon { display:inline-flex;flex:0 0 auto;width:26px;height:26px;align-items:center;justify-content:center;border-radius:8px;color:#fff; }
.message-row__collab-icon.is-task { background:var(--screen-color-primary,#4a7d6d); }
.message-row__collab-icon.is-vote { background:var(--screen-color-cinnabar,#b4543c); }
.message-row__collab-title { min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:13.5px;color:var(--screen-text-strong); }
.message-row__collab-chip { flex:0 0 auto;padding:1px 7px;border-radius:999px;background:var(--screen-bg-soft);color:var(--screen-text-muted);font-size:10.5px;font-style:normal;font-weight:600; }
.message-row__collab-chip.is-active-chip { color:var(--screen-color-primary,#4a7d6d);background:rgba(74,125,109,.12); }
.message-row__collab-chip.is-muted-chip { color:var(--screen-text-muted);background:var(--screen-bg-soft); }
.message-row__collab-desc { margin:0;max-height:66px;overflow:auto;color:var(--screen-text-secondary);font-size:12px;line-height:1.5;white-space:pre-wrap;word-break:break-word; }
.message-row__collab-meta { display:flex;align-items:center;gap:4px;margin:0;color:var(--screen-text-muted);font-size:11.5px; }
.message-row__collab-stats { margin:0;color:var(--screen-text-secondary);font-size:11.5px;font-weight:600; }
.message-row__collab-stats[data-tone='done'] { color:var(--screen-color-primary,#4a7d6d); }
.message-row__collab-stats[data-tone='plain'] { font-weight:500; }
.message-row__collab-card footer { display:flex;flex-wrap:wrap;align-items:center;gap:8px; }
.message-row__collab-card footer button { flex:none;white-space:nowrap; }
/* 次级按钮底色走主题 token：写死 #fff 会在暗色主题下白块突兀 */
.message-row__collab-action { display:inline-flex;align-items:center;gap:4px;padding:5px 12px;border-radius:8px;border:1px solid var(--screen-border-hairline);color:var(--screen-text-strong);font-size:12px;font-weight:600;background:var(--screen-bg-card);cursor:pointer; }
.message-row__collab-action.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-primary,#4a7d6d);border-color:transparent; }
.message-row__collab-action.is-done { color:var(--screen-color-primary,#4a7d6d);background:rgba(74,125,109,.12);border-color:transparent;cursor:default; }
.message-row__collab-options { display:flex;flex-direction:column;gap:6px;margin:0;padding:0;list-style:none; }
.message-row__collab-options li { display:grid;grid-template-columns:minmax(0,1fr) 64px auto;align-items:center;gap:7px; }
.message-row__collab-option-label { min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;color:var(--screen-text-secondary);font-size:12px; }
.message-row__collab-option-bar { height:5px;overflow:hidden;background:var(--screen-bg-soft);border-radius:999px; }
.message-row__collab-option-bar i { display:block;height:100%;background:var(--screen-color-cinnabar,#b4543c);border-radius:999px;transition:width .35s ease; }
.message-row__collab-option-count { flex:0 0 auto;color:var(--screen-text-muted);font-size:10.5px;white-space:nowrap; }
.message-row__game-card:hover { border-color:var(--screen-color-cinnabar); }
.message-row__game-icon { display:grid;width:38px;height:38px;flex:0 0 auto;place-items:center;color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-radius:10px; }
.message-row__game-copy { display:flex;min-width:0;flex:1;flex-direction:column;gap:2px; }
.message-row__game-copy strong { font-size:12.5px; }
.message-row__game-copy small { overflow:hidden;color:var(--screen-text-secondary);font-size:10.5px;text-overflow:ellipsis;white-space:nowrap; }
.message-row__game-cta { display:inline-flex;flex:0 0 auto;align-items:center;gap:3px;color:var(--screen-color-cinnabar);font-size:11px;font-weight:700; }
/* 引用回复 */
.message-row__bubble--quote { display:flex;flex-direction:column;min-width:0; }
.message-row__quoted { margin-bottom:6px;padding:5px 8px;background:var(--screen-color-primary-soft);border-left:2px solid var(--portal-accent,var(--screen-color-accent));border-radius:4px;color:var(--screen-text-secondary);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;line-height:1.5; }
.message-row__quoted .im-face { --face-size:1.4em; }
.message-row__quoted b { margin-right:4px;color:var(--screen-color-primary);font-weight:600; }
/* 引用原消息为图片/视频：缩略图代替"[图片]/[视频]"占位（视频取首帧+播放角标，点击整卡跳原消息） */
.message-row__quoted-media { display:inline-block;max-width:96px;max-height:64px;vertical-align:middle;border-radius:5px;object-fit:cover; }
.message-row__quoted-media--video { position:relative;min-width:72px;aspect-ratio:4/3;background:#000; }
.message-row__quoted-media--video .video-cover { display:block;width:100%;height:100%;max-height:none;object-fit:cover; }
.message-row__quoted-play { position:absolute;inset:0;display:grid;place-items:center;color:#fff;background:rgba(15,23,32,.32);font-style:normal; }
/* 带缩略图的引用卡：解除两行截断（缩略图不该被 clamp 裁掉） */
.message-row__quoted:has(.message-row__quoted-media) { -webkit-line-clamp:unset; }
.message-row__quote-text { white-space:pre-wrap;overflow-wrap:anywhere; }
/* @提及高亮：普通提及为主题色；提及本人（含 @所有人）加底色强提醒 */
.message-row__mention { color:var(--screen-color-primary);font-weight:600; }
.message-row__mention.is-me { padding:0 3px;background:var(--screen-color-primary-soft);border-radius:4px; }
.message-row.is-mine .message-row__mention { color:var(--screen-text-primary);text-decoration:underline;text-underline-offset:2px; }
.message-row__bubble[data-bubble-theme] :is(.message-row__quoted, .message-row__mention) {
  color: var(--bubble-ink);
}
.message-row__bubble[data-bubble-theme] .message-row__quoted {
  background: color-mix(in srgb, var(--bubble-ink) 8%, transparent);
  border-color: color-mix(in srgb, var(--bubble-ink) 46%, transparent);
}
.message-row__bubble[data-bubble-theme] .message-row__quoted b { color: inherit; }
.message-row__bubble[data-bubble-theme] .message-row__mention.is-me {
  background: color-mix(in srgb, var(--bubble-ink) 15%, transparent);
}
/* 引用卡可点击跳原消息 + 跳转定位后的高亮闪烁 */
.message-row__quoted { cursor:pointer; }
[data-media-index].is-jump-flash { outline:3px solid var(--screen-color-primary);outline-offset:2px; }
.message-row.is-jump-flash { animation:message-jump-flash 1.6s ease; }
@keyframes message-jump-flash {
  0% { background:var(--screen-color-cinnabar-soft); }
  100% { background:transparent; }
}
/* 定位到 body 或聊天小窗的独立菜单。 */
.message-menu { --sliding-highlight-background:var(--portal-soft,var(--screen-bg-soft));--sliding-highlight-radius:8px;position:fixed;z-index:var(--im-floating-menu-layer,1810);min-height:0;width:max-content;min-width:112px;max-width:calc(100vw - 16px);max-height:calc(100dvh - 16px);padding:4px;overflow:auto;background:var(--portal-surface,var(--screen-bg-card));border:1px solid var(--screen-border-hairline);border-radius:12px;box-shadow:var(--screen-shadow-elevated); }
.message-menu[data-contained] {
  position: absolute;
  z-index: 1;
  left: clamp(4px, var(--im-menu-x, 4px), calc(100% - var(--im-menu-width, 112px) - 4px));
  top: clamp(4px, var(--im-menu-y, 4px), calc(100% - var(--im-menu-height, 48px) - 4px));
  min-width: min(112px, calc(100% - 8px));
  max-width: calc(100% - 8px);
  max-height: calc(100% - 8px);
  overflow: auto;
  overscroll-behavior: contain;
  pointer-events: auto;
}
.message-menu button { display:block;width:100%;min-height:36px;padding:0 12px;color:var(--screen-text-primary);background:transparent;border:0;border-radius:8px;font-size:13px;line-height:1;text-align:left;cursor:pointer; }
.message-menu .message-menu__danger { color:var(--screen-color-danger); }
.message-row__selection {
  display: flex;
  align-self: center;
  max-width: 100%;
  border-radius: 20px;
  color: var(--ink);
  background: var(--lg-surface);
  box-shadow: var(--lg-depth);
  user-select: none;
}
.message-row__selection button {
  padding: 0 12px;
  min-height: 44px;
  color: inherit;
  background: transparent;
  border: 0;
  font-size: 14px;
  white-space: nowrap;
}
.message-row__time { justify-self:center;margin-block:6px 11px;color:var(--screen-text-secondary);font-family:var(--portal-mono,var(--screen-font-numeric));font-size:11px; }
.message-row__line { display:flex;align-items:flex-start;gap:10px; }
.message-row__avatar { display:grid;flex:0 0 auto;place-items:center;border-radius:50%; }
button.message-row__avatar { cursor:pointer; }
.message-row__body { position:relative;display:flex;min-width:0;max-width:min(72%,620px);flex-direction:column;align-items:flex-start;gap:3px; }
.message-row__hover-time {
  display: none;
  position: absolute;
  bottom: 100%;
  padding-inline: 4px;
  color: var(--screen-text-secondary);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  line-height: 14px;
  white-space: nowrap;
  pointer-events: none;
}
@media (hover: hover) {
  .message-row__body:hover > .message-row__hover-time { display: block; }
}
.message-row__file { display:grid;width:min(245px,100%);min-height:62px;grid-template-columns:auto minmax(0,1fr) auto;align-items:center;gap:9px;padding:8px;text-align:start; }
.message-row__file:where(:not([data-bubble-theme], [data-chat-side='self'])) { border-radius:10px; }
.message-row__file:enabled { cursor:pointer; }
.message-row__file:hover:enabled { border-color:var(--screen-border-hover); }
.message-row__file-mark { display:grid;width:34px;height:38px;place-items:center;border-radius:7px;background:var(--screen-bg-soft);color:var(--screen-color-primary); }
.message-row__file-download,.message-row__file-copy { color:inherit; cursor:pointer; background:none; padding:0; text-align:start; border:0; }
.message-row__file-download { width:32px; height:36px; display:grid; place-items:center; }
.message-row__file-copy { display:grid;min-width:0;gap:4px; }
.message-row__file-copy strong { overflow:hidden;font-size:13px;line-height:1.25;text-overflow:ellipsis;white-space:nowrap; }
.message-row__file-copy small { color:var(--screen-text-secondary);font-size:11px;line-height:1.25; }
.message-row__file[data-bubble-theme] :is(.message-row__file-mark, .message-row__file-copy small) { color: var(--bubble-ink); }
.message-row__file[data-bubble-theme] .message-row__file-mark {
  background: color-mix(in srgb, var(--bubble-ink) 8%, transparent);
}
.message-row__file[data-bubble-theme]:hover:enabled {
  border-color: color-mix(in srgb, var(--bubble-border), var(--bubble-ink) 40%);
}
.message-row__sender {
  display: inline-flex;
  box-sizing: border-box;
  width: max-content;
  max-width: 100%;
  flex-wrap: wrap;
  align-items: center;
  gap: 3px 4px;
  padding: 0 4px;
  color: var(--screen-text-secondary);
  font-size: 11px;
  line-height: 1.3;
  white-space: nowrap;
}
.message-row.is-mine .message-row__sender { justify-content: flex-end; }
.message-row__sender-name {
  flex: none;
  max-width: 100%;
  white-space: normal;
  overflow-wrap: anywhere;
}
.message-row__sender :deep(.im-title-strip) {
  flex: none;
  block-size: auto;
  overflow: visible;
  justify-content: inherit;
  row-gap: 3px;
}
.message-row__sender :deep(.im-title-strip)::before { content: none; }
.message-row__sender-origin {
  max-width: 100%;
  min-width:0;
  overflow:hidden;
  color:var(--screen-text-muted);
  text-overflow:ellipsis;
  font-size:10px;
}
.message-row__bubble { position:relative;padding:9px 13px;line-height:1.62;white-space:pre-wrap; }
.message-row__bubble--markdown { white-space:normal;max-width:100%; }
.message-row__link {
  color: var(--portal-accent, var(--screen-color-primary));
  text-decoration: underline;
  text-underline-offset: 2px;
  overflow-wrap: anywhere;
}
.message-row__link:hover { opacity: .82; }
.message-row__bubble[data-bubble-theme] .message-row__link { color: var(--bubble-ink); }
/* 网页链接富媒体预览卡片（左图右文：真实封面图 + 两行标题 + 摘要 + 站点来源） */
.message-row__link-card {
  display: flex;
  width: min(376px, 100%);
  align-items: stretch;
  gap: 12px;
  padding: 10px 12px;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-hairline, var(--screen-border-hairline));
  border-radius: 13px;
  box-shadow: 0 3px 12px rgb(0 0 0 / 5%);
  text-decoration: none;
  cursor: pointer;
  transition: border-color 150ms ease, box-shadow 150ms ease, background-color 150ms ease;
}
.message-row__link-card.is-attached {
  margin-top: 4px;
}
.message-row__link-card.is-loading {
  opacity: .84;
}
.message-row__link-card:hover {
  border-color: var(--portal-accent, var(--screen-color-primary));
  box-shadow: 0 6px 18px rgb(0 0 0 / 8%);
}
.message-row__link-card-media {
  position: relative;
  flex: 0 0 84px;
  width: 84px;
  height: 84px;
  border-radius: 9px;
  overflow: hidden;
  background: var(--portal-soft, var(--screen-bg-soft));
  border: 1px solid var(--portal-hairline, var(--screen-border-hairline));
  align-self: center;
}
.message-row__link-card-thumb {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.message-row__link-card-body {
  display: flex;
  flex: 1 1 auto;
  min-width: 0;
  flex-direction: column;
  justify-content: space-between;
  gap: 4px;
  padding: 1px 0;
}
.message-row__link-card-title {
  font-size: 13.5px;
  font-weight: 650;
  line-height: 1.38;
  color: var(--portal-text, var(--screen-text-primary));
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}
.message-row__link-card-desc {
  font-size: 12px;
  line-height: 1.45;
  color: var(--portal-muted, var(--screen-text-secondary));
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}
.message-row__link-card-meta {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  margin-top: 2px;
  min-width: 0;
  font-size: 11.5px;
  color: var(--portal-muted, var(--screen-text-secondary));
}
.message-row__link-card-meta span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.message-row__link-card-favicon {
  width: 14px;
  height: 14px;
  flex: none;
  border-radius: 3px;
  object-fit: cover;
}
.message-row__link-card-icon {
  flex: none;
  color: var(--portal-muted, var(--screen-text-secondary));
}
@media (max-width: 540px) {
  .message-row__link-card {
    width: min(330px, 100%);
    gap: 10px;
    padding: 9px 10px;
  }
  .message-row__link-card-media {
    flex-basis: 72px;
    width: 72px;
    height: 72px;
  }
}
html[data-portal-theme='tech'] .message-row__link-card {
  background: rgba(14, 24, 38, .86);
  border-color: rgba(56, 189, 248, .22);
  box-shadow: 0 6px 20px rgba(0, 0, 0, .32);
}
html[data-portal-theme='tech'] .message-row__link-card:hover {
  border-color: rgba(56, 189, 248, .55);
  box-shadow: 0 8px 24px rgba(14, 165, 233, .18);
}
.message-row__status { font-size:10px; }
.message-row__read-placeholder { height: 24px; }
.message-row__group-read {
  display: inline-flex;
  min-height: 24px;
  align-items: center;
  gap: 3px;
  padding: 0 4px;
  border: 0;
  border-radius: 4px;
  background: transparent;
  font-size: 11px;
  cursor: pointer;
}
.message-row__group-read:hover { text-decoration: underline; }
.message-row__group-read:focus-visible { outline: 2px solid var(--screen-color-accent); outline-offset: 1px; }
.message-row__retry-inline,.message-row__discard-inline { margin-left:4px;padding:4px 6px;font-size:11px;text-decoration:underline; }
.message-row__retry-inline { color:var(--screen-color-primary); }
.message-row__discard-inline { color:inherit; }
.message-row__retry-inline:disabled { opacity:.6;cursor:not-allowed; }
.message-row.is-mine .message-row__line { flex-direction:row-reverse; }
.message-row.is-mine .message-row__body { align-items:flex-end; }
/* 纯 emoji 文字：去气泡、放大（微信式） */
.message-row__bubble.is-big-emoji { padding:0;background:none;border-color:transparent;box-shadow:none;font-size:30px;line-height:1.25; }
.message-row.is-mine .message-row__bubble.is-big-emoji { background:none;border-color:transparent; }
/* 行内小表情条：与对端文本气泡内联小表情保持一致尺寸，不强行拉成大表情或相册网格 */
.message-row__bubble--emoji-strip { display:inline-flex;flex-wrap:wrap;align-items:center;gap:3px;padding:7px 11px; }
.message-row__bubble--emoji-mixed { overflow-wrap:anywhere; }
.message-row__bubble--emoji-mixed .message-row__inline-emoji,
.message-row__image-caption .message-row__inline-emoji { vertical-align:-0.24em;margin:0 1px; }
.message-row__emoji-strip-text { white-space:pre-wrap;overflow-wrap:anywhere;margin-inline-end:2px; }
.message-row__inline-emoji { display:inline-grid;place-items:center;padding:0;background:transparent;border:0;border-radius:4px;cursor:zoom-in;line-height:1; }
.message-row__inline-emoji:disabled { cursor:default; }
.message-row__inline-emoji:focus-visible { outline:2px solid var(--screen-color-primary);outline-offset:2px; }
.message-row__inline-emoji img { display:block;object-fit:contain; }
/* 图片消息 */
.message-row__body { --chat-media-width:min(52vw,232px); --chat-media-ratio:4 / 3; }
.message-row__imagewrap { position:relative;max-width:100%; }
.message-row__gallery { width:min(300px,65vw);max-width:100%;margin:0; }
.message-row__gallery--video, .message-row__videowrap {
  width:var(--chat-media-width); max-width:100%;
}
.message-row__media-list { display:grid;gap:6px; }
.message-row__media-list > div { min-width:0; }
.message-row__image-caption { margin:5px 0 0;color:var(--screen-text-secondary);font-size:12px;overflow-wrap:anywhere;white-space:pre-wrap; }
/* 合并图片额外留出展开按钮的空间 */
.message-row__imagestack { max-width:100%; }
/* 内置表情包：方形大表情，不裁切、不圆角 */
.message-row__imagewrap.is-sticker { max-width:120px; }
.message-row__imagewrap.is-sticker .message-row__image { border-radius:0; }
.message-row__imagewrap.is-sticker .message-row__image img { max-height:none;object-fit:contain; }
.message-row__image { position:relative;display:block;width:fit-content;max-width:100%;padding:0;background:none;border:0;border-radius:10px;overflow:hidden;cursor:zoom-in; }
.message-row__image:disabled { cursor:default; }
/* 缩略图：按原图比例等比缩小（max 约束，不裁切），点开灯箱看原图 */
.message-row__image img { display:block;max-width:100%;width:auto;height:auto; }
.message-row__imagewrap:not(.is-sticker) .message-row__image, .message-row__media-list .message-row__image {
  width:100%; aspect-ratio:var(--chat-media-ratio); border-radius:12px; background:var(--screen-bg-soft);
}
.message-row__imagewrap:not(.is-sticker) .message-row__image img, .message-row__media-list .message-row__image img {
  width:100%; height:100%; object-fit:contain;
}
.message-row__imagewrap.is-photo { width:var(--photo-width); --chat-media-ratio:var(--photo-ratio); }
.message-row__image:has(.message-row__shape) { min-height:68px;min-width:min(76px, 100%); }
.message-row__shape { position:absolute;right:5px;bottom:5px;background:rgba(0,0,0,.68);color:white;border-radius:6px;padding:3px 6px;font-size:12px; }
@media (max-width:767px) {
  .message-row__imagewrap.is-photo { width:var(--photo-mobile-width); --chat-media-ratio:var(--photo-mobile-ratio); }
}
.message-row__placeholder { display:grid;min-width:160px;min-height:120px;place-items:center;padding:14px;color:var(--screen-text-placeholder);background:var(--screen-bg-card);border:1px dashed var(--screen-border-color);border-radius:10px;font-size:11px; }
.message-row__media-error { display:grid;min-width:140px;min-height:88px;place-items:center;padding:14px;color:var(--screen-text-placeholder);background:var(--screen-bg-card);border:1px dashed var(--screen-border-color);border-radius:10px;font-size:11px; }
/* 上传中遮罩 */
.message-row__overlay { position:absolute;inset:0;display:grid;place-items:center;background:rgba(26,26,26,.28);border-radius:10px; }
.message-row__spinner { width:22px;height:22px;border:2.5px solid rgba(255,255,255,.4);border-top-color:#fff;border-radius:50%;animation:message-row-spin .8s linear infinite; }
@keyframes message-row-spin { to { transform:rotate(360deg); } }
/* 失败遮罩：原因 + 重发按钮 */
.message-row__overlay.is-failed { display:flex;flex-direction:column;align-items:center;justify-content:center;gap:7px;background:rgba(26,26,26,.56);border-radius:10px;padding:10px; }
.message-row__overlay-error { max-width:220px;color:#fff;font-size:10px;line-height:1.4;text-align:center;overflow-wrap:anywhere; }
/* 语音消息 */
.message-row__voice-wrap { display:grid;max-width:100%;justify-items:start;gap:5px; }
.message-row.is-mine .message-row__voice-wrap { justify-items:end; }
.message-row__voice { display:flex;width:var(--voice-length,128px);min-width:128px;max-width:min(260px,calc(100vw - 92px));padding:11px 14px;align-items:center;gap:7px;cursor:pointer;font-size:12px;user-select:none;transition:transform var(--motion-duration-120ms) var(--motion-ark-ease-press),filter var(--motion-duration-120ms) var(--motion-ark-ease-press); }
.message-row__voice:active { transform:scale(.985);filter:brightness(1.04); }
.message-row__voice .app-icon { flex:0 0 auto;color:var(--screen-color-primary); }
.message-row__voice-bar { width:3px;height:16px;background:var(--screen-color-primary);border-radius:2px;opacity:.7; }
.message-row__voice[data-bubble-theme] .app-icon { color: var(--bubble-ink); }
.message-row__voice[data-bubble-theme] .message-row__voice-bar { background: var(--bubble-ink); }
.message-row__voice-bar:nth-child(3) { height:10px; }
.message-row__voice-bar:nth-child(4) { height:18px; }
.message-row__voice-bar:nth-child(5) { height:12px; }
.message-row__voice-bar:nth-child(6) { height:8px; }
/* 视频消息：行内播放器 + 右下角时长角标 */
.message-row__video-frame { position:relative; }
.message-row__videowrap.is-uploading .chat-video { opacity:.72; }
.message-row__voice.is-playing .message-row__voice-bar { animation:chat-voice-bar .9s ease-in-out infinite; }
@keyframes chat-voice-bar { 50% { transform:scaleY(.4); } }
.message-row__voice span { margin-left:3px; }
/* 未听角标：气泡右上角的小红点（与微信一致） */
.message-row__voice { position:relative; }
.message-row__voice-dot { position:absolute;top:5px;right:5px;width:8px;height:8px;background:#f5483b;border-radius:50%; }
.message-row__voice-transcript { display:grid;gap:3px;max-width:min(280px,calc(100vw - 92px)); }
.message-row__voice-transcribe { display:inline-flex;min-height:28px;align-items:center;gap:4px;padding:0 9px;color:var(--screen-color-primary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-hairline);border-radius:14px;font-size:11px;cursor:pointer; }
.message-row__voice-transcribe:disabled { opacity:.58;cursor:wait; }
.message-row__voice-transcript-text,.message-row__voice-transcript-error { margin:0;padding:7px 9px;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border-radius:9px;font-size:12px;line-height:1.5;overflow-wrap:anywhere; }
.message-row__voice-transcript-error { color:var(--screen-color-danger); }
/* 收藏为表情：统一图片查看器右下角动作。 */
.message-lightbox__collect { display:flex;min-height:38px;padding:0 16px;align-items:center;gap:7px;color:#fff;background:rgba(247,244,236,.1);border:1px solid rgba(247,244,236,.14);border-radius:19px;font-size:12px;font-weight:600;cursor:pointer; }
.message-lightbox__collect:hover { background:rgba(247,244,236,.2); }
.message-lightbox__collect.is-collected { color:#fff;background:var(--screen-color-success); }

@media (prefers-reduced-motion: no-preference) {
  .message-row__image.has-thumbnail:not(:disabled)::after {
    position: absolute;
    inset: 0;
    background: radial-gradient(ellipse at 15% 75%, rgb(249 230 202 / 43%), transparent 65%);
    opacity: 0;
    pointer-events: none;
    content: '';
  }

  html[data-portal-theme='tech'] .message-row__image.has-thumbnail:not(:disabled)::after {
    background: linear-gradient(110deg, transparent 30%, rgb(100 232 218 / 35%) 50%, transparent 70%);
  }

  .message-row__image.has-thumbnail:is(:hover, :focus-visible):not(:disabled)::after {
    animation: message-image-brush 560ms ease-out;
  }

  html[data-portal-theme='tech'] .message-row__image.has-thumbnail:is(:hover, :focus-visible):not(:disabled)::after {
    animation: message-image-scan 500ms var(--screen-ease);
  }

  .message-row__image.has-thumbnail:active:not(:disabled) img { scale: .96; }

  .message-row__image img,
  .message-row__avatar :deep(.app-avatar),
  .message-row__game-icon {
    transition: scale 215ms var(--screen-ease), box-shadow 215ms ease;
  }

  button.message-row__avatar:is(:hover,:focus-visible) :deep(.app-avatar) {
    scale: 1.085;
    box-shadow: 0 0 0 2px var(--screen-bg-page), 0 0 0 3px var(--screen-color-accent);
  }

  .message-row__game-card:is(:hover,:focus-visible) .message-row__game-icon { scale: .9; }
}

@media (prefers-reduced-motion: reduce) {
  .message-row[data-animate-in] {
    animation-name: chat-message-fade;
    animation-duration: 100ms !important;
  }
  .message-row__voice.is-playing .message-row__voice-bar { animation: none; }
}

@keyframes message-image-brush {
  0% { opacity: 0; scale: .7; }
  47% { opacity: 1; }
  100% { opacity: 0; scale: 1.3; }
}

@keyframes message-image-scan {
  0% { opacity: 0; translate: -65% 0; }
  51% { opacity: 1; }
  100% { opacity: 0; translate: 65% 0; }
}

@media (max-width:767px) {
  .message-row { padding-inline:12px }
  .message-row__body { max-width:min(78%, calc(100% - 46px)) }
  .message-row__body > * { min-width:0; max-inline-size:100%; overflow-wrap:anywhere; }
  .message-row__collab-card footer { gap:6px; }
  .message-row__collab-card footer button { padding:7px 10px; min-height:34px; }
  .message-row__body :is(p, div).message-row__bubble:not(.is-big-emoji) { font-size: 16px; line-height: 1.5; padding: 9px 12px; }
  .message-row__time { font: 12px/1.4 var(--portal-sans); }
  /* 手机上菜单条目加高，长按后好点准 */
  .message-menu button { min-height:40px;padding:0 16px; }
}
.message-row__role.is-bot {
  color: var(--screen-color-primary);
  background: color-mix(in srgb, var(--screen-color-primary) 13%, transparent);
  border: 1px solid color-mix(in srgb, var(--screen-color-primary) 34%, transparent);
}
.message-row__site-badge {
  flex: none;
  display: inline-flex;
  align-items: center;
  padding: 0 5px;
  border-radius: 4px;
  font-size: 10.5px;
  font-weight: 700;
  line-height: 1.5;
}
.message-row__site-badge.is-accent {
  color: var(--screen-color-primary);
  background: color-mix(in srgb, var(--screen-color-primary) 13%, transparent);
}
.message-row__site-badge.is-neutral {
  color: var(--screen-text-secondary);
  background: var(--screen-bg-soft);
}
.message-row.is-bot .message-row__bubble {
  border-color: color-mix(in srgb, var(--screen-color-primary) 34%, var(--screen-border-hairline));
  background: linear-gradient(155deg,
    color-mix(in srgb, var(--screen-color-primary) 6%, var(--screen-bg-card)),
    var(--screen-bg-card));
}
html[data-portal-theme='tech'] .message-row.is-bot .message-row__bubble {
  border-color: color-mix(in srgb, var(--screen-color-accent) 52%, transparent);
  background: linear-gradient(155deg,
    color-mix(in srgb, var(--screen-color-accent) 12%, var(--screen-bg-card)),
    color-mix(in srgb, var(--screen-color-primary) 7%, var(--screen-bg-card)));
  box-shadow: 0 0 22px -10px color-mix(in srgb, var(--screen-color-accent) 62%, transparent);
}
html[data-portal-theme='tech'] .message-row__role.is-bot {
  color: var(--screen-color-accent);
  background: color-mix(in srgb, var(--screen-color-accent) 14%, transparent);
  border-color: color-mix(in srgb, var(--screen-color-accent) 44%, transparent);
}
@media (any-pointer: coarse) {
  .message-menu button { min-height:44px; }
  .message-row.is-bot button.message-row__avatar { min-width:48px; min-height:48px; margin:-6px; }
}
</style>
