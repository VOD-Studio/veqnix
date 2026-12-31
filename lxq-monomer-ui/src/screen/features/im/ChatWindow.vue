<template>
  <section ref="chatWindowElement" class="chat-window" :class="{ 'has-conversation': conversation, 'is-floating': windowMode !== 'full' }">
    <div v-if="contained" ref="overlayOutlet" class="chat-window__overlays"></div>
    <ChatMediaViewer v-if="mediaStart && conversation" :start="mediaStart" :messages="messages"
      :conversation="conversation" :has-more="hasMore" :has-newer="hasNewer" :container="overlayOutlet"
      :sender-of="senderOf" @close="mediaStart = null" @change="syncCard"
      @jump="(id, options) => emit('jump', id, options)" />
    <template v-if="conversation">
      <header ref="conversationHeader" class="chat-window__header" tabindex="-1" :aria-label="conversationTitle">
        <span v-if="draftKey" :key="draftKey" class="chat-window__channel-trace" aria-hidden="true"></span>
        <button class="chat-window__back" type="button" aria-label="返回会话列表" @click="$emit('back')">
          <AppIcon :name="inApp ? 'chevron-left' : 'arrow-left'" :size="inApp ? 22 : 19" />
        </button>
        <div class="chat-window__title-pill">
          <template v-if="isFederatedDirect">
            <button v-if="federatedDirectPeerId" type="button" class="chat-window__peer-avatar" aria-label="查看对方资料"
                    @click="openProfile(federatedDirectPeerId, $event)">
              <AppAvatar :name="federatedDirectTitle" :src="conversation.groupAvatar" :size="40" />
            </button>
            <span v-else class="chat-window__direct-avatar">
              <AppAvatar :name="federatedDirectTitle" :src="conversation.groupAvatar" :size="40" />
            </span>
            <div class="chat-window__identity" @click="phoneComposer && federatedDirectPeerId && openProfile(federatedDirectPeerId, $event)">
              <strong>{{ federatedDirectTitle }}</strong>
              <div class="chat-window__identity-meta">
                <span>{{ isArchived ? '跨站私聊已归档' : '跨站私聊' }}</span>
                <span v-if="isFederatedTyping" class="chat-window__typing chat-feedback" data-tone="active" role="status">
                  对方正在输入<span class="chat-window__typing-dots" aria-hidden="true"><i></i><i></i><i></i></span>
                </span>
                <ImPresence v-else-if="!isArchived && (Boolean(conversation.online) || members.some((member) => member.federationId && member.online))" :online="true" />
              </div>
            </div>
          </template>
          <!-- 群聊头部：头像打开群资料卡；右侧管理按钮仍直达管理抽屉。 -->
          <template v-else-if="isGroup">
            <button type="button" class="chat-window__peer-avatar" aria-label="查看群资料"
                    @click="emit('group-profile', conversation.groupId, $event)">
            <GroupAvatar
              :name="conversation.groupName"
              :src="conversation.groupAvatar"
              :members="groupMemberAvatars"
              :size="40"
            />
            </button>
            <div class="chat-window__identity" @click="phoneComposer && emit('group-profile', conversation.groupId, $event)">
              <strong>{{ conversation.groupName }}</strong>
              <div class="chat-window__identity-meta">
                <span>共 {{ conversation.memberCount || 0 }} 人<template v-if="myRoleText"> · {{ myRoleText }}</template><template v-if="isFederated"> · {{ isArchived ? '跨站群已归档' : '跨站群' }}</template></span>
                <span v-if="isFederatedTyping" class="chat-window__typing chat-window__typing-group chat-feedback" data-tone="active" role="status">
                  <span class="chat-window__typing-text">{{ groupTypingText }}</span><span class="chat-window__typing-dots" aria-hidden="true"><i></i><i></i><i></i></span>
                </span>
              </div>
            </div>
          </template>
          <!-- 单聊头部 -->
          <template v-else>
            <button type="button" class="chat-window__peer-avatar" aria-label="查看对方资料"
                    v-shared="{ name: MOMENT_AVATAR_NAME, id: conversation.peerUserId, instance: `chat-peer:${conversation.conversationId}`, optOut: windowMode !== 'full' }"
                    @click="openProfile(conversation.peerUserId, $event)">
              <BotPortrait v-if="conversation.peerBot && !conversation.peerAvatar"
                           :name="remarkStore.peerNameOf(conversation)"
                           :size="40" />
              <AvatarPendant
                v-else
                :name="remarkStore.peerNameOf(conversation)"
                :src="conversation.peerAvatar"
                :size="40"
                :frame="peerAppearance?.avatarFrameId"
                :grayscale="!conversation.online"
              />
            </button>
            <div class="chat-window__identity" @click="phoneComposer && openProfile(conversation.peerUserId, $event)">
              <strong>{{ remarkStore.peerNameOf(conversation) }}<span v-if="conversation.peerBot" class="chat-window__bot-pill">AI 伙伴</span></strong>
              <div class="chat-window__identity-meta">
                <ImPresence :online="conversation.online" :away="conversation.away" :bot="conversation.peerBot" />
                <span v-if="peerTyping" class="chat-window__typing chat-feedback" data-tone="active" role="status">
                  对方正在输入<span class="chat-window__typing-dots" aria-hidden="true"><i></i><i></i><i></i></span>
                </span>
                <span v-else-if="conversation.peerBot" class="chat-window__peer-handle">{{ conversation.online ? '全站 AI 好友 · 记住你的说话风格' : '全局机器人已暂停' }}</span>
                <span v-else-if="!canInvite(conversation) && conversation.peerUserName" class="chat-window__peer-handle">@{{ conversation.peerUserName }}</span>
              </div>
              <ImTitleStrip class="chat-window__peer-titles" :titles="peerAppearance?.titles" />
            </div>
            <QqInviteButton v-if="canInvite(conversation)" class="chat-window__invite" :peer="conversation" variant="compact" />
          </template>
        </div>
        <div ref="headerActions" class="chat-window__header-actions" :class="{ 'is-compact': compactHeader }"
             @keydown.esc="closeHeaderMenu">
          <button v-if="compactHeader" ref="headerToggle" class="chat-window__more-actions" type="button"
                  aria-label="更多会话操作" :aria-expanded="headerMenuOpen" @click="toggleHeaderMenu">
            <AppIcon name="more" :size="23" />
          </button>
          <div class="chat-window__action-list" :hidden="compactHeader && !headerMenuOpen"
               @click="onHeaderAction">
          <button v-if="sharedPlaybackRequested && canControlMusic" class="chat-window__music-btn"
                  :class="{ 'is-playing': musicCanPause }" type="button"
                  :title="musicControlLabel" :aria-label="musicControlLabel" @click="toggleChatMusic">
            <AppIcon :name="musicCanPause ? 'pause' : 'play'" :size="16" />
          </button>
          <button class="chat-window__search-btn" type="button" title="查找聊天记录" aria-label="查找聊天记录"
                  aria-haspopup="dialog" @click="$emit('search-history', $event.currentTarget)">
            <AppIcon name="search" :size="17" />
          </button>
          <button v-if="isGroup && !isFederatedDirect" class="chat-window__group-manage" type="button" title="群管理" aria-label="群管理"
                  @click="$emit('group-manage', $event.currentTarget)">
            <AppIcon name="users" :size="17" />
          </button>
          <slot name="header-actions" />
          </div>
          <span class="chat-window__connection" :class="`is-${connectionState}`" :title="connectionLabel" role="status">
            <span>{{ connectionLabel }}</span>
          </span>
        </div>
      </header>

      <GroupAnnouncementBar v-if="showAnnouncement"
                            :preview="conversation.announcementPreview" :unread="conversation.announcementUnread"
                            @open="emit('open-announcement', $event)" />
      <div class="chat-window__history-area">
      <YunduArt v-if="yundu && windowMode === 'full'" scene="bamboo" class="yd-chat-bamboo" />
      <!-- 科技主题动态赛博遥测光效层（pointer-events: none，不遮挡任何消息与交互） -->
      <div class="chat-window__tech-stage" aria-hidden="true">
        <span class="chat-window__tech-grid"></span>
        <span class="chat-window__tech-orb chat-window__tech-orb--a"></span>
        <span class="chat-window__tech-orb chat-window__tech-orb--b"></span>
        <span class="chat-window__tech-scanline"></span>
        <span class="chat-window__tech-particles">
          <i></i><i></i><i></i><i></i><i></i><i></i>
        </span>
      </div>
      <GroupPinBar v-if="showPins" :key="conversation.groupId" :pins="pins" :can-manage="canPin"
                   :expanded="pinsExpanded" @toggle="pinsExpanded = $event" @jump="emit('jump-pin', $event)"
                   @unpin="emit('unpin-pin', $event)" />
      <div ref="messageList" class="chat-window__messages" role="region" aria-label="聊天消息" tabindex="0"
           @scroll.passive="onScroll" @scrollend="finishSmoothFollow" @load.capture="onContentLoad"
           @wheel.passive="cancelSmoothFollow" @pointerdown.passive="cancelSmoothFollow" @keydown="onHistoryKeydown">
        <div class="chat-window__history">
          <button v-if="hasMore" type="button" :class="{ 'tech-loading tech-loading--inline': loadingOlder }"
                  :disabled="loadingOlder" @click="requestOlder">
            {{ loadingOlder ? '历史消息同步中…' : '查看更早消息' }}
          </button>
          <span v-else-if="messages.length">没有更早的消息了</span>
        </div>

        <div v-if="loading && !messages.length" class="chat-window__loading tech-loading">历史消息同步中…</div>
        <div v-else-if="!messageRows.length" class="chat-window__empty">
          <YunduArt v-if="yundu && windowMode === 'full'" scene="boats" class="yd-chat-first" />
          <span v-else><AppIcon name="message" :size="28" :stroke-width="1.6" /></span>
          <strong>还没有消息</strong>
        </div>

        <div ref="messageLog" role="log" aria-label="会话记录" aria-relevant="additions">
        <MessageBubble
          v-for="row in renderedMessageRows"
          :key="row.key"
          :row-key="row.key"
          @preview-media="mediaStart = $event"
          :animate-in="animateInIds.has(row.key)"
          :message="row.message"
          :stack="row.stack"
          :mine="isMine(row.message)"
          :show-time="showTime(row.index)"
          :show-name="isGroup && !isFederatedDirect"
          :show-receipt="!isGroup"
          :group-read-summaries="isGroup && isMine(row.message) ? groupReadSummaries : null"
          :retry-enabled="chatEnabled"
          :popup-enabled="viewing"
          :overlay-target="overlayOutlet"
          :name="row.sender.name"
          :avatar="row.sender.avatar"
          :sender-role="!isGroup && !isMine(row.message) && conversation.peerBot ? 4 : row.sender.role"
          :sender-site-badges="row.sender.siteBadges"
          :sender-domain="row.sender.domain"
          :sender-address="row.sender.address"
          :appearance="row.sender.appearance"
          :current-user-id="accountId"
          :can-mention="canUseGroupTools && isMentionableMember(memberMap.get(String(row.message.senderId)))"
          :can-direct-message="canMessageFederatedMembers"
          :can-pin="canPin"
          :can-reedit="Number(row.message.msgType) === 4 && !isMuted && !isArchived && !!recalledText(draftKey, row.message.msgId)"
          :can-pat="!isArchived && !isFederatedDirect && !isMuted"
          :archived="isArchived"
          :pinned="pinnedMessageIds.has(String(row.message.msgId))"
          :pinned-message-ids="row.stack ? pinnedMessageIds : null"
          :resolve-quote="resolveQuote"
          :next-voice-message="nextVoiceMessage"
          @retry="$emit('retry-message', $event)"
          @group-readers="readersMessageId = $event"
          @peer="openProfile"
          @bot-profile="openBotProfile"
          @quote="startQuote"
          @mention="onMentionFromBubble"
          @pat="$emit('pat', $event)"
          @message-federated="emit('message-federated', $event)"
          @revoke="$emit('revoke', $event)"
          @reedit="reeditMessage"
          @delete-message="$emit('delete-message', $event)"
          @favorite="emit('favorite', $event)"
          @pin="emit('pin', $event)"
          @unpin="emit('unpin', $event)"
          @notice="$emit('notice', $event)"
          @jump="(id, options) => emit('jump', id, options)"
          @open-task="$emit('open-task', $event)"
          @open-vote="$emit('open-vote', $event)"
        />
        </div>
        <div v-if="!isGroup && conversation.peerBot && messageRows.length <= 1 && chatEnabled" class="chat-window__bot-starters" role="group" aria-label="快捷开聊">
          <button v-for="prompt in botQuickStarters" :key="prompt" type="button" class="chat-window__bot-chip" @click="applyBotStarter(prompt)">
            {{ prompt }}
          </button>
        </div>
      </div>
      <AppButton v-if="hasNewer || showScrollBottom" type="plain" class="chat-window__latest" @click="hasNewer ? emit('latest') : returnToLatest()">
        <AppIcon name="chevron-down" :size="14" /> 回到最新
      </AppButton>
      </div>

      <footer class="chat-window__composer">
        <!-- 小窗直接显示面板，避免等待后台主页面的动画帧。 -->
        <Transition name="chat-picker" :css="!contained && !phoneComposer" @before-leave="disableComposerPicker">
          <EmojiPicker v-if="emojiVisible && !isArchived" ref="emojiPicker" class="chat-window__emoji"
                       dynamic :account="accountId" :disabled="!chatEnabled || submitting" @send-face="sendFace"
                       :panel-transition="!contained" @select="insertEmoji" @select-sticker="onStickerPicked">
            <template v-if="phoneComposer && !cloud && hasContent" #extra>
              <button type="button" class="chat-window__extra" :disabled="!chatEnabled" @click="toggleTools">
                <AppIcon name="grid" :size="16" />工具
              </button>
            </template>
          </EmojiPicker>
        </Transition>
        <!-- @ 提及选择浮层（仅群聊）：键入 @ 触发，继续打字实时过滤 -->
        <Transition name="chat-picker" :css="!contained" @before-leave="disableComposerPicker">
          <MentionPicker v-if="mentionVisible && canUseGroupTools" ref="mentionPicker" class="chat-window__mention"
                         :members="mentionCandidates" :can-mention-all="canMentionAll" :query="mentionQuery"
                         :autofocus="false" @pick="insertMention" @close="closeMention()" />
        </Transition>
        <!-- 其他站点机器人的命令：消息开头键入 / 触发 -->
        <Transition name="chat-picker" :css="!contained" @before-leave="disableComposerPicker">
          <CommandPicker v-if="commandVisible" ref="commandPicker" class="chat-window__mention"
                         :items="commandCandidates" @pick="insertCommand" />
        </Transition>
        <!-- 群协作菜单（仅群聊）：发起群任务 / 群投票 -->
        <Transition name="chat-picker" :css="!contained" @before-leave="disableComposerPicker">
          <div v-if="collabMenuVisible && canUseGroupTools" ref="collabMenu" v-sliding-highlight="{ items: 'button' }"
               class="chat-window__collab" role="menu" aria-label="群协作菜单">
            <button type="button" role="menuitem" @click="startCollab('task')">
              <AppIcon name="check" :size="16" />
              <span><strong>发起群任务</strong><small>{{ isFederated && conversation.federation?.role === 'owner' ? '可跨站同步，全群成员可确认' : '全员确认跟踪，可设到点提醒' }}</small></span>
            </button>
            <button type="button" role="menuitem" @click="startCollab('vote')">
              <AppIcon name="chart" :size="16" />
              <span><strong>发起群投票</strong><small>单选/多选，实时统计结果</small></span>
            </button>
          </div>
        </Transition>
        <ChatAlbum v-if="useAlbum" ref="album" :key="draftKey" :active="viewing && chatEnabled"
                   :merge="mergeImages" @update:merge="setMergeImages" @send="sendAlbum" />
        <input ref="imageInputEl" class="chat-window__input-file" type="file" accept="image/*" multiple hidden
               @change="onImagePicked" />
        <input ref="videoInputEl" class="chat-window__input-file" type="file" accept="video/mp4,video/webm,video/ogg,video/quicktime,video/x-matroska,.mp4,.webm,.mov,.mkv,.avi" hidden
               @change="onVideoPicked" />
        <input ref="attachmentInputEl" class="chat-window__input-file" type="file" data-im-attachment multiple hidden
               @change="onAttachmentsPicked" />
        <p v-if="composerStatus" id="chat-composer-status" class="chat-window__composer-status" role="status">{{ composerStatus }}</p>
        <div class="chat-window__input" :class="{ 'is-disabled': isMuted || isArchived }">
          <div v-if="!isArchived" v-show="!phoneComposer || cloud || toolsOpen" ref="toolsPanel"
               role="group" aria-label="聊天工具" @click="onToolChosen" v-sliding-highlight="{ items: 'button' }" class="chat-window__tools" :class="{ 'is-group-grid': compactHeader && isGroup && !isFederatedDirect }">
            <button v-if="!phoneComposer" ref="emojiToggle" type="button" data-emoji-toggle :disabled="!chatEnabled" title="表情" aria-label="选择表情"
                    :aria-expanded="emojiVisible" :class="{ 'is-active': emojiVisible }" @click="toggleEmoji">
              <AppIcon name="smile" :size="17" />
            </button>
            <template v-if="useAlbum">
              <button type="button" :disabled="!chatEnabled" aria-label="相册，选择图片和视频" @click="album?.open()">
                <AppIcon name="image" :size="phoneComposer ? 24 : 17" /><span v-if="phoneComposer">相册</span>
              </button>
              <button type="button" :disabled="!chatEnabled" aria-label="拍照" @click="album?.capture()">
                <AppIcon name="camera" :size="phoneComposer ? 24 : 17" /><span v-if="phoneComposer">拍照</span>
              </button>
            </template>
            <button v-else type="button" :disabled="!chatEnabled" title="发送图片" aria-label="发送图片"
                    @click="imageInputEl?.click()">
              <AppIcon name="image" :size="17" />
            </button>
            <button v-if="!useAlbum" type="button" :disabled="!chatEnabled" title="发送视频" aria-label="发送视频"
                    @click="videoInputEl?.click()">
              <AppIcon name="play" :size="17" />
            </button>
            <button ref="attachmentTrigger" type="button" :disabled="!chatEnabled || recording || !!voicePreview"
                    title="添加文件，单个最多 500 MB，最多 20 个" aria-label="添加文件" @click="attachmentInputEl?.click()">
              <AppIcon name="paperclip" :size="phoneComposer ? 24 : 17" /><span v-if="phoneComposer">文件</span>
            </button>
            <button v-if="!phoneComposer" ref="recordButton" type="button" :disabled="!chatEnabled || microphoneBusy || recording || !!voicePreview"
                    title="录制语音" aria-label="录制语音" :aria-busy="microphoneBusy" @click="startRecording">
              <AppIcon name="mic" :size="17" />
            </button>
            <button type="button" :disabled="!canDeliverMusic" title="分享音乐" aria-label="分享音乐"
                    aria-haspopup="dialog" :aria-expanded="musicShareVisible" :class="{ 'is-active': musicShareVisible }"
                    @click="openMusicShare">
              <AppIcon name="music" :size="phoneComposer ? 24 : 17" /><span v-if="phoneComposer">音乐</span>
            </button>
            <!-- 群协作入口（仅群聊）：发起群任务 / 群投票 -->
            <template v-if="compactHeader && isGroup && !isFederatedDirect">
              <button type="button" :disabled="!chatEnabled || !canUseGroupTools" aria-label="发起群任务" @click="startCollab('task')">
                <AppIcon name="check-circle" :size="24" /><span>群任务</span>
              </button>
              <button type="button" :disabled="!chatEnabled || !canUseGroupTools" aria-label="发起群投票" @click="startCollab('vote')">
                <AppIcon name="chart" :size="24" /><span>群投票</span>
              </button>
            </template>
            <button v-else-if="isGroup && !isFederatedDirect" ref="collabToggle" type="button" :disabled="!chatEnabled"
                    title="群协作：任务 / 投票" aria-label="群协作菜单" :aria-expanded="collabMenuVisible"
                    :class="{ 'is-active': collabMenuVisible }" @click="toggleCollabMenu">
              <AppIcon name="sparkles" :size="phoneComposer ? 24 : 17" /><span v-if="phoneComposer">群协作</span>
            </button>
          </div>
          <!-- 引用条：长按/右键消息选"引用"后出现；被引用的是图片/视频时带缩略图 -->
          <div v-if="quotedMessage" class="chat-window__quote-bar">
            <img v-if="quotedMessage.media?.kind === 'image'" v-resource-image class="chat-window__quote-thumb"
                 :src="imageVariant(quotedMessage.media.url, 's')" alt="" loading="lazy" />
            <VideoCover v-else-if="quotedMessage.media" class="chat-window__quote-thumb" :src="quotedMessage.media.url" />
            <span class="chat-window__quote-text">引用 {{ quotePreview.sender }}：{{ quotePreview.snippet }}</span>
            <button type="button" aria-label="取消引用" @click="quotedMessage = null">
              <AppIcon name="close" :size="12" />
            </button>
          </div>
          <!-- 录音中（电脑端点按录音）：输入行替换为录音状态条；手机端按住说话改用浮层，输入行保持不动 -->
          <div v-if="recording && !holdActive" class="chat-window__recording">
            <span role="status"><i class="chat-window__recording-dot" aria-hidden="true"></i> 正在录音</span>
            <span class="chat-window__recording-time">{{ recordSeconds }} 秒</span>
            <button type="button" class="chat-window__voice-cancel" @click="stopRecording(true)">取消</button>
            <button ref="stopRecordButton" type="button" class="chat-window__voice-send" @click="stopRecording(false)">结束录音</button>
          </div>
          <!-- 录音待发：试听 / 取消 / 发送 -->
          <div v-else-if="voicePreview" class="chat-window__voice-preview">
            <button ref="previewVoiceButton" type="button" class="chat-window__voice-play"
                    :class="{ 'is-playing': previewPlaying }"
                    :aria-label="previewPlaying ? '暂停试听' : '试听录音'" @click="toggleVoicePreview">
              <AppIcon :name="previewPlaying ? 'pause' : 'play'" :size="15" />
              <i class="chat-window__voice-bar"></i><i class="chat-window__voice-bar"></i><i class="chat-window__voice-bar"></i>
            </button>
            <span class="chat-window__voice-duration">{{ voicePreview.seconds }}"，试听无误后发送</span>
            <button type="button" class="chat-window__voice-cancel" @click="discardVoicePreview">取消</button>
            <button type="button" class="chat-window__voice-send" :disabled="!chatEnabled" @click="sendVoicePreview">发送</button>
          </div>
          <template v-else>
            <!-- 暂存图片：粘贴/选择的图先挂在这里预览，Enter 随文字一起发出 -->
            <div v-if="stagedImages.length" class="chat-window__staging">
              <div v-for="item in stagedImages" :key="item.id" class="chat-window__staging-item" role="button"
                   tabindex="0" title="点击预览大图" @click="stagedPreviewUrl = item.preview"
                   @keydown.enter.prevent="stagedPreviewUrl = item.preview">
                <img v-resource-image="{ lazy: false }" :src="item.preview" alt="待发送图片" />
                <button type="button" class="chat-window__staging-remove" aria-label="移除这张图片"
                        @click.stop="removeStagedImage(item.id)">
                  <AppIcon name="close" :size="9" />
                </button>
              </div>
              <span class="chat-window__staging-count">{{ stagedImages.length }}/{{ STAGE_MAX }}</span>
              <!-- 两张及以上才有"怎么发"的选择：合并=叠成一组（对方可左右滑动/展开），逐张=各自独立一条 -->
              <div v-if="stagedImages.length >= 2" v-sliding-highlight="{ items: 'button', selected: '.is-active' }"
                   class="chat-window__stage-mode" role="radiogroup" aria-label="多张图片发送方式">
                <button type="button" role="radio" :aria-checked="mergeImages" :class="{ 'is-active': mergeImages }"
                        @click="setMergeImages(true)">合并展示</button>
                <button type="button" role="radio" :aria-checked="!mergeImages" :class="{ 'is-active': !mergeImages }"
                        @click="setMergeImages(false)">逐张发送</button>
              </div>
            </div>
            <ul v-if="stagedAttachments.length" class="chat-window__attachments" aria-label="待发送文件">
              <li v-for="item in stagedAttachments" :key="item.id" class="chat-window__attachment">
                <button v-if="previewKind(item.file.name)" type="button" :aria-label="'预览 ' + item.file.name" title="预览" @click="stagedFilePreview = item.file">
                  <AppIcon name="eye" :size="17" />
                </button>
                <AppIcon v-else name="file" :size="17" />
                <span class="chat-window__attachment-copy">
                  <strong :title="item.file.name">{{ item.file.name }}</strong>
                  <small>{{ formatAttachmentSize(item.file.size) }}<template v-if="isFederated"> · {{ /\.(html?|svg)$/i.test(item.file.name) ? '跨站可能拦截' : '将跨站共享' }}</template></small>
                </span>
                <button type="button" :aria-label="`移除文件 ${item.file.name}`" @click="removeStagedAttachment(item.id)">
                  <AppIcon name="close" :size="13" />
                </button>
              </li>
            </ul>
            <div v-if="faceDraft.length && !voiceMode" class="chat-window__face-draft" aria-label="表情预览">
              <template v-for="(part, index) in faceDraft" :key="index"><span v-if="part.face" v-face="part.face" role="img" :aria-label="part.face.name" /><template v-else>{{ part.text }}</template></template>
            </div>
            <div class="chat-window__input-row">
              <div ref="inputBox" class="chat-window__input-box">
                <!-- 键盘 / 语音切换（仅手机全屏输入栏），与输入框连成一体，上次选的模式会记住 -->
                <button v-if="phoneComposer && !isArchived" type="button" class="chat-window__quick chat-window__voice-toggle" :disabled="recording || !!voicePreview"
                        :title="voiceMode ? '切换到键盘' : '切换到语音'" :aria-label="voiceMode ? '切换到键盘' : '切换到语音'"
                        :aria-pressed="voiceMode" @click="toggleComposerVoice">
                  <AppIcon :name="voiceMode ? 'keyboard' : (inApp ? 'mic' : 'voice-circle')" :size="inApp ? 21 : 25" :stroke-width="inApp ? 1.75 : 1.65" />
                </button>
                <!-- 语音模式：输入位整条换成「按住 说话」，按住录音、松手进入试听，上滑取消 -->
                <button v-if="voiceMode" class="chat-window__hold-to-talk" ref="recordButton" type="button"
                        :class="{ 'is-holding': holdActive, 'is-cancel': holdCancel }"
                        :disabled="!chatEnabled && !holdActive" :aria-busy="recording"
                        :title="holdLabel" :aria-label="holdLabel" @contextmenu.prevent
                        @pointerdown="onVoicePointerDown" @pointermove="onVoicePointerMove" @pointerup="onVoicePointerUp"
                        @pointercancel="onVoicePointerCancel" @lostpointercapture="onVoicePointerCancel">{{ holdLabel }}</button>
                <textarea
                  v-else
                  ref="inputEl"
                  v-model="input"
                  rows="1"
                  maxlength="2000"
                  enterkeyhint="enter"
                  aria-label="消息内容"
                  :aria-describedby="composerStatus ? 'chat-composer-status' : undefined"
                  :aria-controls="commandVisible ? commandPicker?.listId : undefined"
                  :aria-activedescendant="commandVisible ? commandPicker?.activeOptionId : undefined"
                  :disabled="isMuted || isArchived || !draftKey"
                  :placeholder="isArchived ? '该群已归档' : isMuted ? '你已被群主或管理员禁言' : phoneComposer ? '发消息' : '输入消息'"
                  @focus="onEditorFocus"
                  @beforeinput="captureMentionEdit"
                  @input="onInput"
                  @keydown="onKeydown"
                  @click="updateMentionTrigger"
                  @keyup="onTextareaKeyup"
                  @paste="onPaste" @dragover.prevent @drop="onPaste"
                ></textarea>
                <button v-if="phoneComposer && !isArchived" class="chat-window__quick chat-window__emoji-btn" ref="emojiToggle" type="button" data-emoji-toggle :disabled="!chatEnabled"
                        :aria-label="showKeyboardToggle ? '切换到键盘' : '选择表情'"
                        :aria-expanded="emojiVisible" @click="showKeyboardToggle ? returnToKeyboard() : openEmoji()">
                  <AppIcon :name="showKeyboardToggle ? 'keyboard' : 'smile'" :size="inApp ? 21 : 27" :stroke-width="inApp ? 1.75 : 1.65" />
                </button>
                <button v-if="phoneComposer && !cloud && !isArchived && !hasContent" ref="toolsToggle" type="button" class="chat-window__quick chat-window__more"
                        aria-label="更多聊天功能" :aria-expanded="toolsOpen" :disabled="!chatEnabled" @click="toggleTools">
                  <AppIcon :name="inApp ? 'plus' : 'plus-circle'" :size="inApp ? 20 : 27" :stroke-width="inApp ? 1.8 : 1.65" />
                </button>
                <button v-else-if="!phoneComposer || !isArchived" type="button" class="chat-window__send" :disabled="!canSend" aria-label="发送消息" @mousedown.prevent @click="submit">
                  <AppIcon v-if="!phoneComposer" name="send" :size="18" />
                  <span>发送</span>
                </button>
              </div>
            </div>
          </template>
        </div>
        <!-- 按住说话浮层：音浪 + 计时；上滑进入取消区 -->
        <div v-if="holdActive" class="chat-window__hold-panel" :class="{ 'is-cancel': holdCancel }" role="status" aria-live="assertive">
          <span class="chat-window__hold-cancel">
            <AppIcon :name="holdCancel ? 'close' : 'arrow-up'" :size="14" />
            {{ holdCancel ? '松开手指，取消录音' : '上滑取消' }}
          </span>
          <div class="chat-window__hold-card" :class="{ 'is-live': recording }">
            <i v-for="bar in 5" :key="bar" class="chat-window__hold-wave" :style="{ '--bar': bar }" aria-hidden="true"></i>
            <strong>{{ holdTimeLabel }}</strong>
          </div>
        </div>
      </footer>
      <AttachmentPreview v-if="stagedFilePreview" :file="stagedFilePreview" @close="stagedFilePreview = null" />
      <ImageLightbox :visible="Boolean(stagedPreviewUrl)"
                     :container="overlayOutlet"
                     :urls="stagedPreviewUrl ? [stagedPreviewUrl] : []"
                     @close="stagedPreviewUrl = ''" />
    </template>

    <div v-else-if="unavailable" class="chat-window__welcome" role="status">
      <span><AppIcon name="info" :size="27" /></span>
      <h2>会话暂时无法打开</h2>
      <p>{{ unavailable }}</p>
      <AppButton type="plain" class="chat-window__recovery" @click="emit('back')">返回会话列表</AppButton>
    </div>
    <div v-else class="chat-window__welcome">
      <div v-if="windowMode === 'full' && !narrowScreen" class="chat-window__idle-tools">
        <slot name="header-actions" />
      </div>
      <YunduArt v-if="yundu && windowMode === 'full'" scene="bridge" class="yd-chat-welcome" />
      <div class="chat-window__welcome-mark">
        <button v-if="!reducedMotion" type="button" data-no-scene-pulse aria-label="重播即时协作图标动效" title="重播图标动效"
                @click="welcomeMarkReplay += 1">
          <ServiceIcon v-if="cloud" name="mail" />
          <AppIcon v-else name="message" :size="30" :stroke-width="1.5" />
        </button>
        <span v-else><ServiceIcon v-if="cloud" name="mail" /><AppIcon v-else name="message" :size="30" :stroke-width="1.5" /></span>
        <span v-if="welcomeMarkReplay" :key="welcomeMarkReplay" class="chat-window__welcome-wake" aria-hidden="true"></span>
      </div>
      <h2>选择一个会话开始聊天</h2>
      <p>在会话列表中选择最近会话，或搜索联系人发起私聊。</p>
    </div>
    <AppModal placement="center" :model-value="readersMessageId != null" :container="overlayOutlet" title="已读人员" width="360px"
              @update:model-value="readersMessageId = null">
      <div class="chat-readers" :aria-busy="readersLoading">
        <ul v-if="readers.length" class="chat-readers__list">
          <li v-for="reader in readers" :key="reader.userId">
            <AppAvatar :name="readerName(reader)" :src="reader.avatar" :size="30" />
            <span>{{ readerName(reader) }}</span>
          </li>
        </ul>
        <p v-if="readersError" class="chat-readers__status" role="status">
          已读人员加载失败。<AppButton type="plain" @click="retryReaders">重试</AppButton>
        </p>
        <p v-else-if="!readers.length" class="chat-readers__status" role="status">
          {{ readersLoading ? '正在加载已读人员…' : '暂无已读人员' }}
        </p>
      </div>
    </AppModal>
    <ChatMusicShareDialog v-model="musicShareVisible" :container="overlayOutlet" :conversation-title="conversationTitle"
                          :can-share="canDeliverMusic" :deliver="deliverMusicShare" />
    <!-- 点击顶部、气泡或联系人列表头像弹出的资料卡：可看动态、修改好友备注；本人可改 IM 资料；
         群聊时按角色矩阵追加禁言/设管理员/移出等群管理操作（与群管理抽屉同口径） -->
    <ProfileCard v-if="windowMode === 'full'" can-search
                 @search-history="id => { profileVisible = false; emit('search-history', id) }" :visible="profileVisible" :loading="profileLoading" :profile="profileData"
                 :group-id="isGroup && !isFederatedDirect ? conversation?.groupId : null"
                 :self-id="accountId" :x="profileX" :y="profileY"
                 :moment-trigger="profileTrigger"
                 context-label="群成员管理" :context-actions="profileContextActions"
                 :context-busy="profileActionKey" :show-appearance-action="showAppearanceAction"
                 @close="profileVisible = false" @saved="onProfileSaved"
                 @message="startPrivateChat" @context-action="runGroupMemberAction"
                 @appearance="emit('appearance', $event)"
                 @error="error => emit('notice', error)" />
    <BotProfile ref="botProfile" @mention="insertMention" />
    <GroupMemberConfirm ref="memberConfirm" />
  </section>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import VideoCover from '@/screen/shared/ui/VideoCover.vue'
import GroupMemberConfirm from './GroupMemberConfirm.vue'
import BotProfile from '@/screen/features/im/BotProfile.vue'
import { pastedOriginal } from './originalClipboard'
import { chatPreview as imageVariant } from '@/screen/entities/im/media'
import { canInvite } from './qqInvite'
import QqInviteButton from './QqInviteButton.vue'
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
const botProfile = ref(null)
import { useMediaQuery, useResizeObserver } from '@vueuse/core'
import { inApp } from '@/screen/shared/native'
import { useBackLayer } from '@/screen/veqnix/composables/useBackLayer'
import { useThemeStore } from '@/screen/app/store/theme'
import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AvatarPendant from '@/screen/features/im/AvatarPendant.vue'
import ChatAlbum from './ChatAlbum.vue'
import ChatMusicShareDialog from '@/screen/features/im/ChatMusicShareDialog.vue'
import { splitFaces } from './faces/catalog'
import { vFace } from './faces/render'
import EmojiPicker from '@/screen/features/im/EmojiPicker.vue'
import BotPortrait from '@/screen/features/im/BotPortrait.vue'
import GroupAvatar from '@/screen/features/im/GroupAvatar.vue'
import GroupAnnouncementBar from '@/screen/features/im/GroupAnnouncementBar.vue'
import GroupPinBar from '@/screen/features/im/GroupPinBar.vue'
import CommandPicker from '@/screen/features/im/CommandPicker.vue'
import MentionPicker from '@/screen/features/im/MentionPicker.vue'
import ChatMediaViewer from './ChatMediaViewer.vue'
import MessageBubble from '@/screen/features/im/MessageBubble.vue'
import ProfileCard from '@/screen/features/im/ProfileCard.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import ImPresence from '@/screen/features/im/ImPresence.vue'
import ImTitleStrip from '@/screen/features/im/ImTitleStrip.vue'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import { focusIfDesktop } from '@/screen/shared/utils/focus'
import { MOMENT_AVATAR_NAME } from '@/screen/shared/motion/viewTransition/scopes'
import { vShared } from '@/screen/shared/motion/viewTransition/sharedElement'
import { buildGroupMemberActions, executeGroupMemberAction } from '@/screen/features/im/groupMemberActions.js'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useSitePreferencesStore } from '@/screen/app/store/sitePreferences'
import { useVoicePlaybackStore } from '@/screen/app/store/voicePlayback'
import { FILE_MESSAGE_TYPE, IMAGE_BATCH_MAX, buildMessageRows, galleryItems, galleryQuoteIndex, galleryQuoteLabel, mediaPreviewText, parseAttachmentContent, parseMediaContent } from '@/screen/entities/im/media'
import AttachmentPreview from './AttachmentPreview.vue'
import { IM_ATTACHMENT_STAGE_MAX as ATTACHMENT_STAGE_MAX, canStagePicture, clipboardFiles, previewKind, formatAttachmentSize, validateAttachmentFile } from '@/screen/entities/im/attachmentFiles'
import {
  editableMentionText, groupMemberName, groupPreviewText, isBotMember, mentionLabel, moveDraftMentions,
  publicMentionName, publicMentionText, quotedMentionText, resolveTypedMentions, restoreDraftMentions
} from '@/screen/entities/im/mentions'
import { isFederatedDirectConversation, usesFederatedGroupRules } from '@/screen/entities/im/federation'
import { clearRecalledText, conversationDraftKey, readConversationDraft, recalledText, writeConversationDraft } from '@/screen/features/im/drafts'
import { useBotCommands } from '@/screen/features/im/useBotCommands'
import { useChatScroll } from '@/screen/features/im/useChatScroll'
import { useGroupReadReceipts } from '@/screen/features/im/useGroupReadReceipts'
import { useMicrophonePermission } from '@/screen/features/im/useMicrophonePermission'
import { getLxqMusicPlayer, pauseSharedPlayback, sharedPlaybackRequested, subscribeSharedPlayback } from '@/screen/features/music-player/musicSource'

const props = defineProps({
  conversation: { type: Object, default: null },
  messages: { type: Array, default: () => [] },
  currentUser: { type: Object, default: null },
  accountId: { type: [Number, String], default: null },
  connectionState: { type: String, default: 'disconnected' },
  connectionLabel: { type: String, default: '' },
  connectionError: { type: String, default: '' },
  deliverText: { type: Function, required: true },
  unavailable: { type: String, default: '' },
  windowMode: { type: String, default: 'full' },
  viewing: { type: Boolean, default: true },
  loading: { type: Boolean, default: false },
  loadingOlder: { type: Boolean, default: false },
  hasNewer: Boolean,
  hasMore: { type: Boolean, default: false },
  /** 当前会话正在输入的成员 ID（store typing 帧置位、按人 4 秒自动过期）：单聊即对方，群聊按成员名录解析成称呼 */
  typingUserIds: { type: Array, default: () => [] },
  /** 其他站点机器人正在生成的回复，形状与消息一致且带 draft 标记，不落库 */
  drafts: { type: Array, default: () => [] },
  /** 群成员名录（群聊消息的发送者昵称/头像数据源；单聊忽略） */
  members: { type: Array, default: () => [] },
  pins: { type: Array, default: () => [] },
  canPin: { type: Boolean, default: false },
  showAppearanceAction: { type: Boolean, default: false }
})

const emit = defineEmits(['send-video', 'send-voice', 'send-sticker', 'send-attachment', 'revoke', 'delete-message',
  'retry-message', 'notice', 'jump', 'load-more', 'load-newer', 'latest', 'back', 'read', 'group-profile', 'group-manage', 'pat', 'typing',
  'profile-request', 'profile-saved', 'start-private', 'message-federated', 'create-task', 'create-vote', 'open-task', 'open-vote',
  'open-announcement', 'jump-pin', 'favorite', 'pin', 'unpin', 'unpin-pin', 'appearance', 'search-history'])

const canControlMusic = ref(false)
const musicCanPause = ref(false)
const musicControlLabel = computed(() => musicCanPause.value ? '暂停当前音乐' : '继续播放当前音乐')
const stopMusicSubscription = subscribeSharedPlayback(({ key, pendingKey, playing, loading, error }) => {
  canControlMusic.value = Boolean(pendingKey || (key && !error))
  musicCanPause.value = Boolean(pendingKey || playing || loading)
})
onBeforeUnmount(stopMusicSubscription)

async function toggleChatMusic() {
  if (musicCanPause.value) {
    pauseSharedPlayback()
    return
  }
  try {
    await getLxqMusicPlayer().play()
  } catch (error) {
    emit('notice', error.message || '暂时无法继续播放')
  }
}

const imAppearance = useImAppearanceStore()
const contained = computed(() => props.windowMode === 'pip')
const chatWindowElement = ref(null)
const overlayOutlet = ref(null)
const mediaStart = shallowRef(null)
watch([() => props.conversation?.conversationId, () => props.viewing, overlayOutlet], () => { mediaStart.value = null })
function syncCard(item) {
  const id = CSS.escape(String(item.message.msgId))
  const row = messageLog.value?.querySelector('[data-msg-id="' + id + '"], [data-msg-ids~="' + id + '"]')
  if (!row) return
  row.dispatchEvent(new CustomEvent('preview-card', { detail: { id: item.message.msgId, index: item.index } }))
}
const narrowScreen = useMediaQuery('(max-width: 767px), (pointer: coarse) and (max-height: 767px)')
const phoneComposer = computed(() => narrowScreen.value && props.windowMode === 'full')
const compactHeader = computed(() => inApp && phoneComposer.value)
const headerActions = ref(null)
const headerToggle = ref(null)
const headerMenuOpen = ref(false)
function closeHeaderMenu() {
  if (!headerMenuOpen.value) return
  headerMenuOpen.value = false
  headerToggle.value?.focus({ preventScroll: true })
}
function toggleHeaderMenu() {
  headerMenuOpen.value = !headerMenuOpen.value
  if (headerMenuOpen.value) nextTick(() => headerActions.value?.querySelector('.chat-window__action-list button')?.focus({ preventScroll: true }))
}
function onHeaderAction(event) {
  if (event.target.closest('button')) headerMenuOpen.value = false
}
watch(headerMenuOpen, (open, _, cleanup) => {
  if (!open) return
  const doc = headerActions.value.ownerDocument
  const outside = event => {
    if (!headerActions.value?.contains(event.target)) headerMenuOpen.value = false
  }
  doc.addEventListener('pointerdown', outside, true)
  doc.addEventListener('focusin', outside, true)
  cleanup(() => {
    doc.removeEventListener('pointerdown', outside, true)
    doc.removeEventListener('focusin', outside, true)
  })
})
watch([compactHeader, () => props.conversation?.conversationId], () => { headerMenuOpen.value = false })
useBackLayer(headerMenuOpen, closeHeaderMenu)
const theme = useThemeStore()
const yundu = useYundu()
const cloud = computed(() => !inApp && theme.isCloud && props.windowMode === 'full')
const useAlbum = computed(() => phoneComposer.value || (inApp && props.windowMode === 'full'))
const toolsOpen = ref(false)
const toolsToggle = ref(null)
const toolsPanel = ref(null)
const touchInput = useMediaQuery('(pointer: coarse)')
const reducedMotion = useMediaQuery('(prefers-reduced-motion: reduce)')
const welcomeMarkReplay = ref(0)
const messageList = ref(null)
const messageLog = ref(null)
const inputEl = ref(null)
const input = ref('')
const faceDraft = computed(() => {
  if (!input.value.includes('·')) return []
  const parts = splitFaces(input.value)
  return parts.some(part => part.face) ? parts : []
})
const draftKey = computed(() => conversationDraftKey(props.accountId, props.conversation?.conversationId))
const pinsExpanded = ref(false)
const pinnedMessageIds = computed(() => new Set(props.pins.map((pin) => String(pin.messageId))))
const conversationHeader = ref(null)
const conversationTitle = computed(() => (isFederatedDirect.value ? federatedDirectTitle.value : props.conversation?.groupName)
  || remarkStore.peerNameOf(props.conversation, '当前会话'))
const submitting = ref(false)
let composerUnmounted = false
const imageInputEl = ref(null)
const album = ref(null)

// ---- 渲染行：相邻同批次图片折叠成一行叠图，其余消息各自一行 ----
const messageRows = computed(() => {
  const rows = buildMessageRows(props.messages)
  if (!props.drafts.length || props.hasNewer) return rows
  // 其他站点机器人正在生成的回复排在最后，正式消息到达后由同键的行接替。
  return rows.concat(buildMessageRows(props.drafts).map((row) => ({ ...row, index: row.index + props.messages.length })))
})
const viewing = computed(() => props.viewing && props.windowMode !== 'hidden')
const { followLatest, animateInIds, showScrollBottom, onScroll, onContentLoad, requestOlder, returnToLatest,
  cancelSmoothFollow, finishSmoothFollow, followOutgoing, preserveLayout, jumpToRow } = useChatScroll({
  viewport: messageList,
  log: messageLog,
  rows: messageRows,
  conversationKey: draftKey,
  windowMode: () => props.windowMode,
  viewing: () => viewing.value,
  loading: () => props.loading,
  loadingOlder: () => props.loadingOlder,
  hasMore: () => props.hasMore,
  reducedMotion,
  loadOlder: () => emit('load-more'),
  hasNewer: () => props.hasNewer,
  loadNewer: () => emit('load-newer'),
  markRead: () => { if (viewing.value) emit('read') }
})

watch(() => props.messages, (messages, previous) => {
  // Optimistic messages enter the list before the send acknowledgment or media upload finishes.
  if (viewing.value && messages.some((message) => message.pending && message.clientMsgId && isMine(message)
    && !previous.some((item) => item.clientMsgId === message.clientMsgId && isMine(item)))) {
    if (props.hasNewer) emit('latest')
    else followOutgoing()
  }
})

function jumpToMessageRow(messageId, collapsePins, mediaIndex) {
  // 合并图片的首张之外，按 data-msg-ids 找到整行。
  const id = CSS.escape(String(messageId))
  const row = messageLog.value?.querySelector(`[data-msg-id="${id}"], [data-msg-ids~="${id}"]`)
  if (!row) return false
  if (collapsePins) pinsExpanded.value = false
  if (row.dataset.msgIds) row.dispatchEvent(new CustomEvent('reveal-stack-item', { detail: messageId }))
  if (Number.isInteger(mediaIndex) && mediaIndex >= 0) {
    // 层叠的图集要先切到这一张，更新后才能按序号找到它。
    row.dispatchEvent(new CustomEvent('reveal-gallery-item', { detail: mediaIndex }))
    nextTick(() => jumpToRow(row.querySelector(`[data-media-index="${mediaIndex}"]`) || row))
  } else jumpToRow(row)
  return true
}

function onHistoryKeydown(event) {
  if (event.target === messageList.value && ['ArrowUp', 'ArrowDown', 'PageUp', 'PageDown', 'Home', 'End', ' '].includes(event.key)) {
    cancelSmoothFollow()
  }
}

// ---- 群聊：发送者昵称/头像按成员名录解析 ----
const isGroup = computed(() => props.conversation?.chatType === 'group')
const isFederatedDirect = computed(() => isFederatedDirectConversation(props.conversation))
const showAnnouncement = computed(() => isGroup.value && !isFederatedDirect.value
  && !props.conversation.announcementHidden && Boolean(props.conversation.announcementPreview))
const showPins = computed(() => isGroup.value && !isFederatedDirect.value
  && !props.conversation.pinsHidden && props.pins.length > 0)
watch([showAnnouncement, showPins], () => {
  preserveLayout({ keepReadingPosition: true })
  if (!showPins.value) pinsExpanded.value = false
})
const isFederated = computed(() => isGroup.value && usesFederatedGroupRules(props.conversation?.federation))
const isArchived = computed(() => isFederated.value && Boolean(props.conversation?.federation?.archived))
const peerTyping = computed(() => props.typingUserIds.length > 0)
const isFederatedTyping = computed(() => isFederated.value && !isArchived.value && peerTyping.value)
const composerStatus = computed(() => {
  if (isArchived.value) return isFederatedDirect.value
    ? '跨站私聊已归档，仅可查看历史消息。'
    : '跨站群聊已归档，仅可查看历史消息。'
  if (isMuted.value) {
    const self = memberMap.value.get(String(props.accountId ?? props.currentUser?.userId))
    const until = self?.mutedUntil ? `（截止 ${String(self.mutedUntil).slice(0, 16)}）` : ''
    const reason = self?.muteReason ? ` · 原因：${self.muteReason}` : ''
    return `该群暂时禁止你发言${until}${reason}`
  }
  if (props.connectionState !== 'connected') return '可继续编辑。连接恢复后请手动发送。'
  return props.connectionError || ''
})

/** 本人被禁言（群聊）：输入区整体禁用（后端 REST/WS 同一道闸，双保险） */
const isMuted = computed(() => isGroup.value && Boolean(props.conversation?.muted))

const memberMap = computed(() => {
  const map = new Map()
  ;(props.members || []).forEach((member) => map.set(String(member.userId), member))
  return map
})

// 禁言到期不会产生新的聊天事件，重新读取服务端的有效状态。
watch(() => {
  if (!isMuted.value) return null
  return memberMap.value.get(String(props.accountId ?? props.currentUser?.userId))?.mutedUntil
}, (until, _, cleanup) => {
  const group = props.conversation?.groupId
  if (!group || !until) return
  const deadline = Date.parse(String(until).replace(' ', 'T'))
  if (!Number.isFinite(deadline)) return
  let timer
  let active = true
  async function refreshMute() {
    if (!active || !isMuted.value || props.conversation?.groupId !== group) return
    await Promise.allSettled([im.loadGroupMembers(group, true), im.loadConversations()])
    if (active && isMuted.value) timer = setTimeout(refreshMute, 60000)
  }
  timer = setTimeout(refreshMute, Math.min(2147483647, Math.max(0, deadline - Date.now()) + 500))
  cleanup(() => { active = false; clearTimeout(timer) })
}, { immediate: true })


/** 群「正在输入」点名：称呼与气泡昵称同源（成员名录 + 备注），最多列两人，更多人折叠为「等 N 人」。 */
const groupTypingText = computed(() => {
  const ids = props.typingUserIds
  const named = ids.map((id) => memberMap.value.get(String(id))).filter(Boolean)
    .slice(0, 2).map((member) => groupMemberName(member, remarkStore))
  if (!named.length) return ids.length > 1 ? '多人正在输入' : '有人正在输入'
  return `${named.join('、')}${named.length < ids.length ? `等 ${ids.length} 人` : ''}正在输入`
})

const peerAppearance = computed(() => imAppearance.peers[String(props.conversation?.peerUserId)])
const appearanceUserIds = computed(() => [...new Set([
  ...props.messages.filter((message) => !message.senderFederationId).map(({ senderId }) => senderId),
  ...props.members.filter((member) => !member.federationId).map(({ userId }) => userId),
  props.conversation?.peerUserId
].filter((id) => id != null).map(String))])
watch([draftKey, viewing, () => appearanceUserIds.value.join(',')], ([key, visible], [previousKey, wasVisible] = []) => {
  if (!props.conversation || !visible) return
  const enteringConversation = key !== previousKey || !wasVisible
  // 切换会话复用装扮缓存和在途请求，装扮变更、重连仍由 store 主动失效。
  if (enteringConversation) imAppearance.loadMine().catch(() => {})
  if (appearanceUserIds.value.length) imAppearance.loadPeers(appearanceUserIds.value)
}, { immediate: true })

function senderOf(message) {
  const mine = isMine(message)
  const appearance = mine ? imAppearance.mineOrDefault : imAppearance.peers[String(message.senderId)]
  const myName = props.currentUser?.nickName || props.currentUser?.userName || '我'
  if (!isGroup.value) {
    return {
      name: mine ? myName : remarkStore.peerNameOf(props.conversation, '对方'),
      avatar: mine ? props.currentUser?.avatar : props.conversation?.peerAvatar || '',
      appearance
    }
  }
  const member = memberMap.value.get(String(message.senderId))
  const address = member?.federationId || (!mine && message.senderFederationId)
  const fallbackName = mine ? myName : message.senderDisplayName || address || `用户${message.senderId}`
  return {
    name: member ? groupMemberName(member, remarkStore) : remarkStore.displayNameOf(message.senderId, fallbackName),
    avatar: mine ? props.currentUser?.avatar : member?.avatar || message.senderAvatar || '',
    role: isBotMember(member) ? 4 : member?.status === '0' ? Number(member.role) : 0,
    siteBadges: Array.isArray(member?.siteBadges) && member.siteBadges.length
      ? member.siteBadges
      : (Array.isArray(message.senderSiteBadges) ? message.senderSiteBadges : []),
    domain: address ? String(address).split('@')[1] : '',
    address: address ? String(address) : '',
    appearance: address ? undefined : appearance
  }
}

const renderedMessageRows = computed(() => messageRows.value.map((row) => ({ ...row, sender: senderOf(row.message) })))

/** 当前这条语音之后紧挨着的下一条可播放语音：供播完自动连播（中间隔了别的消息就停）。 */
function nextVoiceMessage(message) {
  const rows = renderedMessageRows.value
  const index = rows.findIndex((row) => row.message === message)
  if (index < 0) return null
  const next = rows[index + 1]?.message
  if (!next || Number(next.msgType) !== 3 || next.failed || next.pending || !parseMediaContent(next)?.url) return null
  return next
}

const myRoleText = computed(() => {
  if (!isGroup.value) return ''
  return ({ 1: '群主', 2: '管理员', 3: '成员' })[Number(props.conversation?.myRole)] || ''
})

/** 群默认头像九宫格数据源：优先用名录缓存（在群成员、含角色排序不可得时按缓存顺序），回退会话 VO 的 memberAvatarList */
const groupMemberAvatars = computed(() => {
  if (!isGroup.value) return []
  const fromRoster = [...memberMap.value.values()]
    .filter((member) => member.status === '0' && member.avatar)
    .map((member) => member.avatar)
  return fromRoster.length ? fromRoster : (props.conversation?.memberAvatarList || [])
})

// ---- 图片发送 ----

const chatEnabled = computed(() => props.connectionState === 'connected' && !isMuted.value && !isArchived.value)
const musicShareVisible = ref(false)
const canDeliverMusic = computed(() => chatEnabled.value && viewing.value && Boolean(draftKey.value)
  && !recording.value && !voicePreview.value && !submitting.value)
let musicShareConversation = ''
watch([draftKey, viewing, isArchived], () => { musicShareVisible.value = false })

function openMusicShare() {
  if (!canDeliverMusic.value) return
  emojiVisible.value = false
  dismissCurrentMentionTrigger()
  collabMenuVisible.value = false
  musicShareConversation = draftKey.value
  musicShareVisible.value = true
}

function deliverMusicShare(text) {
  if (!canDeliverMusic.value || !musicShareVisible.value || draftKey.value !== musicShareConversation) {
    throw new Error('当前会话暂时无法分享音乐')
  }
  return props.deliverText({ text, mentions: [] })
}
const canUseGroupTools = computed(() => isGroup.value && !isFederatedDirect.value && !isArchived.value && !isMuted.value)
const canMessageFederatedMembers = computed(() => Boolean(props.conversation?.federation?.available && !isArchived.value && !isFederatedDirect.value))
const remarkStore = useRemarkStore()
const federatedDirectPeerId = computed(() => {
  if (!isFederatedDirect.value) return null
  return props.conversation?.directPeerUserId
    || props.members.find((item) => item?.federationId)?.userId
    || null
})
const federatedDirectTitle = computed(() => {
  const fallback = props.conversation?.groupName || '跨站私聊'
  return federatedDirectPeerId.value
    ? remarkStore.displayNameOf(federatedDirectPeerId.value, fallback)
    : fallback
})

// ---- 表情面板 ----
const emojiVisible = ref(false)
const emojiPicker = ref(null)
const emojiToggle = ref(null)
let phoneEmojiCaret = null
const inputBox = ref(null)
const showKeyboardToggle = computed(() => emojiVisible.value || (toolsOpen.value && hasContent.value))

function returnToKeyboard() {
  // 在点击手势内同步聚焦，避免移动端拒绝弹出软键盘。
  const caret = phoneEmojiCaret
  inputEl.value?.focus({ preventScroll: true })
  if (caret != null) inputEl.value?.setSelectionRange(caret, caret)
}

function mobileToolTrigger() {
  return toolsToggle.value ?? emojiToggle.value
}

watch([phoneComposer, draftKey, chatEnabled, viewing], () => { toolsOpen.value = false })

function toggleTools() {
  if (!toolsOpen.value) {
    inputEl.value?.blur()
    emojiVisible.value = false
    if (collabMenuVisible.value) toggleCollabMenu()
    dismissCurrentMentionTrigger()
  }
  toolsOpen.value = !toolsOpen.value
  if (toolsOpen.value) nextTick(() => toolsPanel.value?.querySelector('button:enabled')?.focus({ preventScroll: true }))
}

function onToolChosen(event) {
  if (!toolsOpen.value || !event.target.closest('button:enabled')) return
  toolsOpen.value = false
  mobileToolTrigger()?.focus({ preventScroll: true })
}

function onEditorFocus() {
  if (!phoneComposer.value) return
  toolsOpen.value = false
  emojiVisible.value = false
  phoneEmojiCaret = null
  if (collabMenuVisible.value) toggleCollabMenu()
}

function closeEmoji() {
  emojiVisible.value = false
  emojiToggle.value?.focus({ preventScroll: true })
}

function openEmoji() {
  // 语音模式下点表情即回到键盘模式（与微信一致），草稿文字原样保留。
  if (composerVoice.value) {
    composerVoice.value = false
    saveComposerVoice()
  }
  return toggleEmoji()
}

async function toggleEmoji() {
  toolsOpen.value = false
  phoneEmojiCaret = null
  if (phoneComposer.value) inputEl.value?.blur()
  if (emojiVisible.value) {
    closeEmoji()
    return
  }
  mentionVisible.value = false
  emojiVisible.value = true
  await nextTick()
  if (emojiVisible.value) emojiPicker.value?.focusSelected()
}

/** 小表情插入输入框光标处（保持焦点与光标位置） */
function insertEmoji(char) {
  const element = inputEl.value
  if (!element) {
    input.value += char
    return
  }
  // 失焦的 textarea 在触屏再次点按时可能把选区重置到开头。
  const caret = phoneComposer.value ? phoneEmojiCaret : null
  const start = caret ?? element.selectionStart ?? input.value.length
  const end = caret ?? element.selectionEnd ?? start
  if (input.value.length - (end - start) + char.length > 2000) {
    emit('notice', '消息太长，无法再插入表情')
    return
  }
  replaceDraftRange(start, end, char)
  if (phoneComposer.value) phoneEmojiCaret = start + char.length
  nextTick(() => {
    // 手机连续选择时保留表情面板，点输入框才重新唤起键盘。
    if (!phoneComposer.value) element.focus()
    element.setSelectionRange(start + char.length, start + char.length)
    resizeInput()
  })
}

/** 大表情：直接发送，面板收起 */
async function sendFace(token) {
  if (!chatEnabled.value || !draftKey.value || submitting.value) return
  const key = draftKey.value
  submitting.value = true
  try {
    await props.deliverText({ text: token, mentions: [], quote: quotedMessage.value })
    if (draftKey.value !== key) return
    quotedMessage.value = null
    closeEmoji()
  } catch (error) {
    if (draftKey.value === key) emit('notice', error)
  } finally {
    submitting.value = false
  }
}

function onStickerPicked(url) {
  closeEmoji()
  emit('send-sticker', url)
}

// ---- 群协作菜单（仅群聊，2026-12-09）：发起群任务 / 群投票 ----
const collabMenuVisible = ref(false)
const collabToggle = ref(null)
const collabMenu = ref(null)

function onCollabOutside(event) {
  const menu = collabMenu.value
  const toggle = collabToggle.value
  if (menu?.contains(event.target) || toggle?.contains(event.target)) return
  collabMenuVisible.value = false
  document.removeEventListener('pointerdown', onCollabOutside)
}

function toggleCollabMenu() {
  if (collabMenuVisible.value) {
    collabMenuVisible.value = false
    document.removeEventListener('pointerdown', onCollabOutside)
    return
  }
  mentionVisible.value = false
  emojiVisible.value = false
  collabMenuVisible.value = true
  document.addEventListener('pointerdown', onCollabOutside)
}

/** 菜单项点击：关闭菜单并上抛创建意图（弹窗由宿主页面渲染）。 */
function startCollab(kind) {
  collabMenuVisible.value = false
  document.removeEventListener('pointerdown', onCollabOutside)
  if (kind === 'task') emit('create-task')
  else if (kind === 'vote') emit('create-vote')
}

// ---- @ 提及（仅群聊，2026-09-12） ----
const mentionVisible = ref(false)
const mentionPicker = ref(null)
const mentionQuery = ref('')
/** 用户主动按 Esc / 点击外部关闭的 @ 字符下标；同一 @ 继续输入时不再反复弹出 */
const dismissedMentionAt = ref(-1)
// 私人备注只用于草稿显示，按插入区间保留成员身份，即使两人的显示名相同。
let trackedMentions = []
let mentionEdit = null

function captureMentionEdit(event) {
  const { value, selectionStart: start, selectionEnd: end } = event.currentTarget
  const backward = event.inputType === 'deleteContentBackward'
  if (event.cancelable && !event.isComposing && start === end && (backward || event.inputType === 'deleteContentForward')) {
    const pos = backward ? start - 1 : start
    const part = faceDraft.value.find(item => item.face && pos >= item.start && pos < item.start + item.text.length)
    if (part) {
      event.preventDefault()
      replaceDraftRange(part.start, part.start + part.text.length, '')
      nextTick(() => {
        inputEl.value?.setSelectionRange(part.start, part.start)
        resizeInput()
      })
      return
    }
  }
  mentionEdit = { value, start, end, inputType: event.inputType }
}

function replaceDraftRange(start, end, text) {
  const value = input.value
  const next = value.slice(0, start) + text + value.slice(end)
  if (next === value) {
    trackedMentions = trackedMentions.filter((item) => item.end <= start || item.start >= end)
    return
  }
  mentionEdit = { value, start, end }
  input.value = next
  mentionEdit = null
}

watch(input, (after, before) => {
  const edit = mentionEdit?.value === before ? mentionEdit : null
  trackedMentions = moveDraftMentions(before, after, trackedMentions, edit)
  mentionEdit = null
}, { flush: 'sync' })

/** 只允许提及仍在群内的成员。停用的机器人仍显示历史回复。 */
function isMentionableMember(member) {
  return member?.status === '0' && String(member.userId) !== String(props.accountId ?? props.currentUser?.userId)
}
const mentionCandidates = computed(() => {
  const list = [...memberMap.value.values()].filter(isMentionableMember)
  return list.sort((a, b) => Number(isBotMember(b)) - Number(isBotMember(a)))
})

// ---- 其他站点机器人的 / 命令 ----
const commandPicker = ref(null)
const { trigger: commandTrigger, candidates: commandCandidates, update: updateCommands, dismiss: dismissCommands,
  reset: resetCommands } = useBotCommands({
  groupId: () => isFederated.value && !isArchived.value && !isMuted.value ? props.conversation?.groupId : null,
  bots: () => mentionCandidates.value.filter((member) => isBotMember(member) && member.federationId)
})
const commandVisible = computed(() => commandCandidates.value.length > 0 && !mentionVisible.value && !emojiVisible.value)

/** 选中命令：补全名称，需要 @ 机器人才生效的一并补上提及 */
function insertCommand({ member, command }) {
  const { start, query, mentioned } = commandTrigger.value
  const needsMention = command.requiresMention && !isFederatedDirect.value && !mentioned.includes(String(member.userId))
  const label = needsMention ? mentionLabel(member, remarkStore) : ''
  const text = `${label && `${label} `}/${command.name} `
  replaceDraftRange(start, start + 1 + query.length, text)
  if (label) {
    trackedMentions.push({ userId: member.userId, nickName: publicMentionName(member), label, start, end: start + label.length, bot: true })
  }
  resetCommands()
  nextTick(() => {
    const element = inputEl.value
    if (!element) return
    element.focus()
    element.selectionStart = element.selectionEnd = start + text.length
    resizeInput()
  })
}

/** @所有人 仅群主/管理员可见（后端 resolveMentions 同权限兜底） */
const canMentionAll = computed(() =>
  isGroup.value && [1, 2].includes(Number(props.conversation?.myRole)))

/**
 * 邮箱本地段字符：当 @ 紧跟在这些字符之后（如 as@qq.com、12345@qq.com、a.b_c@163.com）时，
 * 属于邮箱/账号输入而非群聊 @ 提及，严禁误触发成员选择器。
 */
const EMAIL_LOCAL_CHAR = /[A-Za-z0-9._%+-]/

/** 光标前的提及查询可以包含联邦地址，例如 @alice@peer.example。 */
const MENTION_TRIGGER = /@([^@\s]{0,320}(?:@[^@\s]{0,255})?)$/

/**
 * 从光标前文本提取有效的 @ 提及触发区段。
 * 规则：@ 必须位于输入开头，或前一个字符不属于邮箱本地段字符（允许空格、换行、中文及标点）。
 */
function findMentionTrigger(beforeCaret) {
  if (!beforeCaret) return null
  const match = MENTION_TRIGGER.exec(beforeCaret)
  if (!match) return null
  const start = beforeCaret.length - match[0].length
  if (start > 0 && EMAIL_LOCAL_CHAR.test(beforeCaret[start - 1])) {
    return null
  }
  return { start, query: match[1] }
}

function onInput(event) {
  // 部分 Android 输入法在选词或空格前一直处于组词状态，v-model 此时仍是上一次的值。
  if (phoneComposer.value && event.isComposing) input.value = event.currentTarget.value
  resizeInput()
  updateMentionTrigger()
  if (chatEnabled.value && (!isGroup.value || isFederated.value) && input.value.trim()) emit('typing')
}

function onTextareaKeyup(event) {
  if (['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) {
    updateMentionTrigger()
  }
}

function updateMentionTrigger() {
  updateCommands(input.value.slice(0, inputEl.value?.selectionStart ?? input.value.length), effectiveMentions)
  if (!canUseGroupTools.value) {
    mentionVisible.value = false
    dismissedMentionAt.value = -1
    return
  }
  const element = inputEl.value
  const caret = element ? (element.selectionStart ?? input.value.length) : input.value.length
  const trigger = findMentionTrigger(input.value.slice(0, caret))
  if (!trigger) {
    mentionVisible.value = false
    mentionQuery.value = ''
    dismissedMentionAt.value = -1
    return
  }
  if (dismissedMentionAt.value === trigger.start) {
    mentionVisible.value = false
    mentionQuery.value = ''
    return
  }
  dismissedMentionAt.value = -1
  mentionVisible.value = true
  mentionQuery.value = trigger.query
  emojiVisible.value = false
}

/** 选中提及：替换触发词为完整 "@展示名 "，记录候选并回焦点 */
function insertMention(member) {
  const nickName = publicMentionName(member)
  const label = mentionLabel(member, remarkStore)
  const element = inputEl.value
  const caret = element?.selectionStart ?? input.value.length
  const trigger = element ? findMentionTrigger(input.value.slice(0, caret)) : null
  const start = trigger?.start ?? caret
  const end = element?.selectionEnd ?? caret
  replaceDraftRange(start, end, label + ' ')
  trackedMentions.push({ userId: member.userId, nickName, label, start, end: start + label.length, bot: isBotMember(member) })
  if (element) {
    nextTick(() => {
      element.focus()
      element.selectionStart = element.selectionEnd = start + label.length + 1
      resizeInput()
    })
  }
  dismissedMentionAt.value = -1
  mentionVisible.value = false
  mentionQuery.value = ''
}

function dismissCurrentMentionTrigger() {
  const element = inputEl.value
  const caret = element ? (element.selectionStart ?? input.value.length) : input.value.length
  const trigger = findMentionTrigger(input.value.slice(0, caret))
  dismissedMentionAt.value = trigger ? trigger.start : -1
  mentionVisible.value = false
}

function closeMention() {
  dismissCurrentMentionTrigger()
  inputEl.value?.focus({ preventScroll: true })
}

function disableComposerPicker(element) {
  element.inert = true
}

/** 手输 @机器人 时一并解析明确的目标成员，始终保留选人时绑定的身份与区间。 */
function effectiveMentions() {
  const result = trackedMentions.filter((item) => {
    const member = memberMap.value.get(String(item.userId))
    return !isBotMember(member || item) || isMentionableMember(member)
  })
  return resolveTypedMentions(input.value, result, mentionCandidates.value, remarkStore)
}

function onDocumentPointerdown(event) {
  const doc = event.currentTarget
  if (event.button !== 0 || doc.querySelector('dialog:modal')) return
  const path = event.composedPath()
  let target
  // 在输入栏内等 click 或 focus 完成再切换，避免按下时移动控件导致触摸落空。
  const insideControls = phoneComposer.value && (path.includes(inputBox.value) || path.includes(recordButton.value))
  if (toolsOpen.value && !path.includes(toolsPanel.value) && !insideControls) {
    toolsOpen.value = false
    target = mobileToolTrigger()
  }
  if (emojiVisible.value && !insideControls && !path.includes(emojiPicker.value?.$el) && !path.includes(emojiToggle.value)) {
    target = emojiToggle.value
    emojiVisible.value = false
  } else if (mentionVisible.value && !path.includes(mentionPicker.value?.$el) && !path.includes(inputBox.value)) {
    target = inputEl.value
    dismissCurrentMentionTrigger()
  } else if (commandVisible.value && !path.includes(commandPicker.value?.$el) && !path.includes(inputBox.value)) {
    target = inputEl.value
    dismissCommands()
  }
  // Respect intentional focus on an outside control; return focus from a blank backdrop.
  if (target && !doc.hidden) doc.defaultView?.requestAnimationFrame(() => {
    if (target.isConnected && target.ownerDocument === doc && !emojiVisible.value && !mentionVisible.value &&
        doc.activeElement === doc.body && !doc.querySelector('dialog:modal')) {
      target.focus({ preventScroll: true })
    }
  })
}

function onDocumentKeydown(event) {
  if (event.key !== 'Escape' || event.defaultPrevented || event.isComposing || event.keyCode === 229 ||
      (!toolsOpen.value && !emojiVisible.value && !mentionVisible.value && !commandVisible.value && !collabMenuVisible.value) || event.currentTarget.querySelector('dialog:modal')) return
  event.preventDefault()
  if (collabMenuVisible.value) {
    toggleCollabMenu()
    const button = phoneComposer.value ? mobileToolTrigger() : collabToggle.value
    button?.focus({ preventScroll: true })
  } else if (toolsOpen.value) {
    toolsOpen.value = false
    mobileToolTrigger()?.focus({ preventScroll: true })
  } else if (emojiVisible.value) closeEmoji()
  else if (mentionVisible.value) closeMention()
  else dismissCommands()
}

watch([chatWindowElement, () => props.windowMode], ([element, mode], _, onCleanup) => {
  if (!element || mode === 'hidden') return
  // Teleport 后用小窗的原始事件判断点击位置，保留节点路径和焦点。
  const doc = element.ownerDocument
  const view = doc.defaultView
  doc.addEventListener('pointerdown', onDocumentPointerdown, true)
  doc.addEventListener('keydown', onDocumentKeydown)
  doc.addEventListener('visibilitychange', onComposerVisibility)
  view?.addEventListener('yunmenhu:resume', onComposerVisibility)
  onCleanup(() => {
    doc.removeEventListener('pointerdown', onDocumentPointerdown, true)
    doc.removeEventListener('keydown', onDocumentKeydown)
    doc.removeEventListener('visibilitychange', onComposerVisibility)
    view?.removeEventListener('yunmenhu:resume', onComposerVisibility)
  })
}, { flush: 'post' })

onBeforeUnmount(() => {
  composerUnmounted = true
  saveDraft(draftKey.value)
  releaseWarmMicrophone()
  onRecorderCleanup()
  discardVoicePreview()
  clearStagedImages()
  document.removeEventListener('pointerdown', onCollabOutside)
})

// ---- 对方资料卡片（点击头像弹出，QQ 风格） ----
const memberConfirm = ref(null)
const profileVisible = ref(false)
watch([() => props.conversation?.groupId, profileVisible], () => memberConfirm.value?.cancel())
const profileLoading = ref(false)
const profileData = ref(null)
const profileX = ref(0)
const profileY = ref(0)
const profileTrigger = shallowRef(null)

const botQuickStarters = [
  '你好呀，介绍一下你自己吧',
  '帮我查一下北京今天的天气',
  '搜索一下今天有什么科技新闻',
  '帮我画一张赛博朋克猫咪图',
  '帮我开一局五子棋房间'
]

function applyBotStarter(prompt) {
  if (!prompt || submitting.value) return
  input.value = prompt
  nextTick(() => {
    if (canSend.value) submit()
    else inputEl.value?.focus()
  })
}

function openBotProfile(message) {
  const member = memberMap.value.get(String(message.senderId))
  const person = isGroup.value ? { ...message, ...member } : props.conversation
  botProfile.value.show(person, canUseGroupTools.value && isMentionableMember(member))
}

async function openProfile(userId, event) {
  if (!isGroup.value && props.conversation?.peerBot && String(userId) === String(props.conversation.peerUserId)) {
    return botProfile.value.show(props.conversation)
  }
  if (!userId) return
  const cachedMember = memberMap.value.get(String(userId))
  const resolvedId = Number(userId) === -2 && cachedMember?.globalBotUserId
    ? cachedMember.globalBotUserId : userId
  if (contained.value) {
    emit('profile-request', { userId: resolvedId, event })
    return
  }
  profileTrigger.value = event?.currentTarget ?? null
  const anchor = profileTrigger.value?.getBoundingClientRect?.()
  profileX.value = event?.clientX || (anchor ? anchor.left + anchor.width / 2 : window.innerWidth / 2)
  profileY.value = event?.clientY || anchor?.bottom || 120
  profileVisible.value = true
  profileLoading.value = true
  profileData.value = null
  try {
    const loaded = await im.loadUserProfile(resolvedId)
    profileData.value = loaded?.federationId || !cachedMember?.federationId
      ? loaded
      : { ...cachedMember, ...loaded, federationId: cachedMember.federationId }
  } catch (error) {
    if (cachedMember?.federationId) {
      profileData.value = {
        ...cachedMember,
        remark: remarkStore.displayNameOf(cachedMember.userId, cachedMember.remark || cachedMember.nickName)
      }
    } else {
      profileVisible.value = false
      emit('notice', error)
    }
  } finally {
    profileLoading.value = false
  }
}

/** 资料卡保存（签名/拍一拍）或换头像成功：回填卡片数据并给绿条提示（失败经 error 事件走红条） */
function onProfileSaved(profile, message) {
  profileData.value = profile
  emit('profile-saved', profile)
  emit('notice', { message: message || '资料已保存', tone: 'success' })
}

/** 群成员资料卡的“发消息”：关闭浮卡并交给页面创建/切换单聊（跨站成员走跨站私聊）。 */
function startPrivateChat(userId) {
  const remoteAddress = profileData.value?.federationId
  profileVisible.value = false
  if (remoteAddress) {
    emit('message-federated', remoteAddress)
    return
  }
  emit('start-private', userId)
}

// ---- 群聊资料卡的群管理操作（与群管理抽屉同一套权限矩阵） ----
const im = useImStore()
watch([followLatest, viewing, draftKey], () => {
  im.readingConversationId = viewing.value && !followLatest.value ? props.conversation?.conversationId : null
}, { immediate: true })
onBeforeUnmount(() => { im.readingConversationId = null })
watch(() => props.windowMode, mode => {
  if (mode === 'pip' && props.hasNewer) emit('latest')
})
function readerName(reader) {
  return im.groupDisplayName(props.conversation?.groupId, reader.userId, reader.displayName || '用户' + reader.userId)
}

const { summaries: groupReadSummaries, selectedId: readersMessageId, readers, readersLoading, readersError, retryReaders } =
  useGroupReadReceipts(() => viewing.value ? props.conversation?.groupId : null, () => props.messages, () => props.accountId,
    () => im.groupReadVersion, () => props.connectionState)
const profileActionKey = ref('')

/** 资料卡目标在当前群内的在册成员记录（单聊/已退群/名录未加载则无管理操作） */
const profileGroupMember = computed(() => {
  if (isFederatedDirect.value || isArchived.value) return null
  if (!isGroup.value || !profileData.value) return null
  const member = memberMap.value.get(String(profileData.value.userId))
  return member?.status === '0' ? member : null
})

const profileContextActions = computed(() => {
  if (!profileGroupMember.value) return []
  return buildGroupMemberActions({
    myRole: Number(props.conversation?.myRole),
    member: profileGroupMember.value,
    currentUserId: props.currentUser?.userId,
    federation: props.conversation?.federation
  })
})

async function runGroupMemberAction(key) {
  const member = profileGroupMember.value
  const action = profileContextActions.value.find((item) => item.key === key)
  const groupId = props.conversation?.groupId
  if (!groupId || !member || !action || profileActionKey.value) return
  profileActionKey.value = key
  try {
    const originalGroup = groupId
    const options = await memberConfirm.value.ask(action, member, props.conversation)
    if (!options || !profileVisible.value || props.conversation?.groupId !== originalGroup
        || profileGroupMember.value?.userId !== member.userId) return
    await executeGroupMemberAction(originalGroup, member, key, options)
    // 成功后同步成员名录与左侧会话列表（禁言标记/角色/成员数随 store 刷新回流到 props）
    await im.loadGroupMembers(groupId, true)
    await im.loadConversations().catch(() => {})
    if (key === 'remove') profileVisible.value = false
    emit('notice', { message: action.successLabel || `${action.label}成功`, tone: 'success' })
  } catch (error) {
    emit('notice', error)
  } finally {
    profileActionKey.value = ''
  }
}

// ---- 暂存图片（微信式）：粘贴/选图先进输入框上方的预览区，Enter 随文字一起发出 ----
const STAGE_MAX = IMAGE_BATCH_MAX
const stagedImages = ref([])

// 多图发送方式：合并（叠成一组）/ 逐张；默认逐张，只有用户主动选择时才叠放
// 旧版 Android 会把默认勾选也写进旧偏好，升级后重新从逐条展示开始。
const MERGE_PREF_KEY = 'lxq:im-stack-media'
function readMergePref() {
  try { return localStorage.getItem(MERGE_PREF_KEY) === '1' } catch { return false }
}
const mergeImages = ref(readMergePref())

function setMergeImages(value) {
  mergeImages.value = value
  try { localStorage.setItem(MERGE_PREF_KEY, value ? '1' : '0') } catch { /* 隐私模式无存储：仅当次生效 */ }
}

/** 暂存图片的大图预览地址（objectURL，与暂存项同一个，随暂存清理而失效） */
const stagedPreviewUrl = ref('')

function addStagedImages(files) {
  if (!files.length || !draftKey.value || isMuted.value || isArchived.value) return
  const valid = []
  const extra = []
  for (const file of files) {
    if (canStagePicture(file)) valid.push(file)
    else extra.push(file)
  }
  if (extra.length) stageFiles(extra)
  if (!valid.length) return
  const room = STAGE_MAX - stagedImages.value.length
  if (valid.length > room) emit('notice', new Error(`一次最多发送 ${STAGE_MAX} 张图片`))
  valid.slice(0, Math.max(room, 0)).forEach((file) => {
    stagedImages.value.push({
      id: `stage-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      file,
      preview: URL.createObjectURL(file)
    })
  })
}

function removeStagedImage(id) {
  const index = stagedImages.value.findIndex((item) => item.id === id)
  if (index < 0) return
  if (stagedPreviewUrl.value === stagedImages.value[index].preview) stagedPreviewUrl.value = ''
  URL.revokeObjectURL(stagedImages.value[index].preview)
  stagedImages.value.splice(index, 1)
}

function clearStagedImages() {
  stagedPreviewUrl.value = ''
  stagedImages.value.forEach((item) => URL.revokeObjectURL(item.preview))
  stagedImages.value = []
}

// ---- 引用回复：长按/右键消息 →"引用"，输入框上方出现引用条 ----
const quotedMessage = ref(null)

/** 生成引用摘要：文字取前 60 字，媒体给占位文案 */
function quoteSnippetOf(message) {
  const type = Number(message.msgType)
  if (type === 1) return String(message.content || '').slice(0, 60)
  if (type === 5) {
    try { return String(JSON.parse(message.content)?.text || '').slice(0, 60) } catch { return '引用回复' }
  }
  if ([2, 3, 6, 7, 10, 11].includes(type)) return mediaPreviewText(type, message.content)
  if (type === FILE_MESSAGE_TYPE) {
    const file = parseAttachmentContent(message)
    return file ? `[文件] ${file.name}` : '[文件]'
  }
  return '[消息]'
}

/** 引用的媒体缩略（仅图片/视频；语音走占位文案）：URL 已由 parseMediaContent 归一化带网关前缀 */
function quoteMediaOf(message, snippet) {
  const type = Number(message.msgType)
  if (type !== 2 && type !== 6) return null
  const media = parseMediaContent(message)
  const items = galleryItems(media)
  const index = galleryQuoteIndex(snippet)
  if (index >= 0) {
    const item = items[index]
    return item && galleryQuoteLabel(items, index) === snippet ? { kind: item.kind, url: item.url, index } : null
  }
  // 未指定某一张的旧引用或配文引用不能误显示成第一张。
  if (items.length > 1) return null
  return media?.url ? { kind: media.kind, url: media.url, duration: media.duration } : null
}

// 引用只发送公开快照。原消息仍在本地时，引用条和气泡可按查看者解析人名与提及。
const quoteSources = computed(() => new Map(props.messages.filter(message => message.msgId)
  .map(message => [String(message.msgId), message])))

function resolveQuote(id, sender, snippet, senderId) {
  const source = quoteSources.value.get(String(id))
  const snapshot = quotedMentionText(snippet, props.conversation?.federation, props.members, remarkStore)
  if (!source) {
    if (isGroup.value && senderId != null) {
      sender = im.groupDisplayName(props.conversation.groupId, senderId, sender)
    }
    return { sender, snippet: snapshot }
  }
  // 原消息编辑后，新的提及区间不能套用到旧快照。
  const sameText = source.mentionList?.length && snippet === quoteSnippetOf(source)
  return {
    sender: isGroup.value ? senderOf(source).name : sender,
    snippet: sameText ? groupPreviewText(snippet, source.msgType, source.mentionList, props.members, remarkStore) : snapshot,
    media: quoteMediaOf(source, snippet)
  }
}

const quotePreview = computed(() => {
  const quote = quotedMessage.value
  return quote && resolveQuote(quote.id, quote.sender, quote.snippet, quote.senderId)
})

function reeditMessage(id) {
  const key = draftKey.value
  const draft = recalledText(key, id)
  if (!draft) return emit('notice', new Error('已超过重新编辑时间'))
  if (isArchived.value || isMuted.value || submitting.value || !inputEl.value) {
    return emit('notice', new Error('暂时无法编辑，请稍后再试'))
  }
  const offset = input.value.length + (input.value ? 1 : 0)
  const { text, mentions } = editableMentionText(draft.text, draft.mentions, memberMap.value, remarkStore)
  if (offset + text.length > 2000) return emit('notice', new Error('合并后超过 2000 字，请先处理现有草稿'))
  if (draft.quote && quotedMessage.value && String(draft.quote.id) !== String(quotedMessage.value.id)) {
    return emit('notice', new Error('当前已引用其他消息，请先处理现有引用'))
  }
  replaceDraftRange(input.value.length, input.value.length, (offset ? '\n' : '') + text)
  trackedMentions.push(...mentions.map(item => ({ ...item, start: offset + item.start, end: offset + item.end })))
  if (draft.quote) quotedMessage.value = draft.quote
  clearRecalledText(key, id)
  mentionVisible.value = false
  emojiVisible.value = false
  inputEl.value.focus()
  nextTick(() => {
    if (draftKey.value !== key) return
    inputEl.value?.setSelectionRange(input.value.length, input.value.length)
    resizeInput()
  })
}

function startQuote(message, itemIndex) {
  if (!message?.msgId || message.federationStatus === 'pending') {
    emit('notice', new Error('消息还未送达，稍等一下再引用'))
    return
  }
  if (message.federationStatus === 'rejected') return
  const mine = isMine(message)
  const member = memberMap.value.get(String(message.senderId))
  const publicName = member ? publicMentionName(member) : message.senderDisplayName || '群成员'
  const snippet = galleryQuoteLabel(galleryItems(parseMediaContent(message)), itemIndex) || quoteSnippetOf(message)
  quotedMessage.value = {
    id: message.msgId,
    senderId: message.senderId,
    snippet,
    sender: isGroup.value ? publicName : mine ? '我' : senderOf(message).name,
    media: quoteMediaOf(message, snippet)
  }
  emojiVisible.value = false
  nextTick(() => focusIfDesktop(inputEl.value))
}

/** 气泡侧发起的 @（头像菜单"@ 昵称"，仅群聊）：把发送者插入输入框光标处 */
function onMentionFromBubble(message) {
  if (!canUseGroupTools.value) return
  const member = memberMap.value.get(String(message?.senderId))
  if (isMentionableMember(member)) insertMention(member)
}

// 语音：手机端「按住说话、松手进入试听再发送」（支持上滑取消）；电脑端录完试听再发。
const VOICE_MAX_SECONDS = 60
const VOICE_MIME_TYPES = ['audio/webm;codecs=opus', 'audio/webm', 'audio/ogg;codecs=opus', 'audio/ogg', 'audio/mp4']
const COMPOSER_VOICE_KEY = 'lxq-chat-composer-voice:v1'
const voicePlayback = useVoicePlaybackStore()
const { microphonePermission, microphoneBusy, acquireMicrophone } =
  useMicrophonePermission(chatWindowElement, () => props.windowMode)
const recording = ref(false)
const recordSeconds = ref(0)
const recordButton = ref(null)
const stopRecordButton = ref(null)
const previewVoiceButton = ref(null)
const holdActive = ref(false)
const holdCancel = ref(false)
/** 手机输入栏的语音模式：输入位整条换成「按住 说话」，上次选的模式会记住 */
const composerVoice = ref(readComposerVoice())
const voiceMode = computed(() => composerVoice.value && phoneComposer.value)
/** 语音模式下提前打开并保持的麦克风：按下即录，不吃掉开头的字 */
const warmStream = shallowRef(null)
let warmTask = null
let warmAttempted = false
/** 录音待发：{ url(试听用), blob, seconds, ext, mime } */
const voicePreview = ref(null)
const previewPlaying = ref(false)
let previewAudio = null
let recorder = null
let recorderWindow = null
let recorderStream = null
let recorderChunks = []
let recordStartedAt = 0
let clearRecordTimer = null
let recordCancelled = false
let recordingKey = null
let recordingMode = 'preview'
let holdPointerId = null
let holdPointerStartY = 0
let holdReleaseRequested = false

const sitePrefs = useSitePreferencesStore()

async function requestMicrophonePermission() {
  if (!sitePrefs.microphoneEnabled) {
    emit('notice', { message: '语音录制已关闭，请在「聊天设置」或「系统设置」中开启' })
    return
  }
  if (microphoneBusy.value || recorder) return
  const view = chatWindowElement.value?.ownerDocument.defaultView
  if (!view || view.closed) return
  try {
    const stream = await acquireMicrophone(view)
    stream?.getTracks().forEach((track) => track.stop())
  } catch (error) {
    if (!composerUnmounted && !view.closed) emit('notice', error)
  }
}

function readComposerVoice() {
  try { return localStorage.getItem(COMPOSER_VOICE_KEY) === '1' } catch { return false }
}

function saveComposerVoice() {
  try { localStorage.setItem(COMPOSER_VOICE_KEY, composerVoice.value ? '1' : '0') } catch { /* 存储不可用时仅本次页面内有效 */ }
}

function resetHoldGesture() {
  holdActive.value = false
  holdCancel.value = false
  holdPointerId = null
  holdReleaseRequested = false
}

const holdLabel = computed(() => {
  if (holdCancel.value) return '松开手指，取消录音'
  return holdActive.value ? '松开 试听' : '按住 说话'
})

const holdTimeLabel = computed(() => {
  if (holdCancel.value) return '取消录音'
  if (!recording.value) return '正在打开麦克风…'
  // 最后 10 秒改为倒计时，与微信一致。
  return recordSeconds.value >= VOICE_MAX_SECONDS - 10
    ? `剩余 ${VOICE_MAX_SECONDS - recordSeconds.value} 秒`
    : `0:${String(recordSeconds.value).padStart(2, '0')}`
})

function isStreamLive(stream) {
  return Boolean(stream) && stream.getTracks().some((track) => track.readyState === 'live')
}

function releaseWarmMicrophone() {
  const stream = warmStream.value
  warmStream.value = null
  // 录音器还在用的流由录音收尾时处理。
  if (stream && stream !== recorderStream) stream.getTracks().forEach((track) => track.stop())
}

/** 打开麦克风并留作下一次按住说话；announce=true（用户主动进入语音模式）时失败才提示原因。 */
function warmMicrophone({ announce = false } = {}) {
  const view = chatWindowElement.value?.ownerDocument.defaultView
  if (!view || view.closed || composerUnmounted || microphoneBusy.value || recorder) return null
  const task = acquireMicrophone(view).then((stream) => {
    if (warmTask !== task) {
      stream?.getTracks().forEach((track) => track.stop())
      return null
    }
    warmTask = null
    if (!voiceMode.value || composerUnmounted || view.closed || recorder || !isStreamLive(stream)) {
      stream?.getTracks().forEach((track) => track.stop())
      return null
    }
    warmStream.value = stream
    return stream
  }, (error) => {
    if (warmTask === task) warmTask = null
    // 权限引导由浏览器或原生端自己负责；只有用户主动进入语音模式时才说明原因。
    if (announce && !composerUnmounted && !view.closed) emit('notice', error)
    return null
  })
  warmTask = task
  return task
}

/**
 * 不由用户触发的预热（进入页面、回到前台）该不该试：App 内权限状态可靠，没授权就不去弹系统框；
 * 浏览器的权限状态不一定准（没询问过也可能直接可录），只有明确拒绝才不试。
 */
function canWarmSilently() {
  const state = microphonePermission.value
  if (state === 'granted') return true
  return !inApp && state !== 'denied' && state !== 'insecure' && state !== 'unsupported'
}

/** 语音模式下麦克风随时待命；离开语音模式、切到后台或会话不可用时释放。 */
function syncWarmMicrophone({ request = false } = {}) {
  if (!voiceMode.value || !viewing.value || !chatEnabled.value || isArchived.value || !sitePrefs.microphoneEnabled ||
      composerUnmounted) {
    if (!recorder) releaseWarmMicrophone()
    return
  }
  if (isStreamLive(warmStream.value) || warmTask || microphoneBusy.value || recorder) return
  if (request) {
    warmAttempted = true
    warmMicrophone({ announce: true })
    return
  }
  // 系统授权只随用户进入语音模式申请一次；静默预热在尚未确认授权时每次进入语音模式也只试一次。
  if (canWarmSilently() && (microphonePermission.value === 'granted' || !warmAttempted)) {
    warmAttempted = true
    warmMicrophone()
  }
}

watch([voiceMode, draftKey, viewing, chatEnabled, isArchived, microphonePermission, () => sitePrefs.microphoneEnabled],
  () => syncWarmMicrophone(), { flush: 'post' })

function onComposerVisibility() {
  const doc = chatWindowElement.value?.ownerDocument
  if (!doc) return
  if (doc.hidden) {
    // 切到后台先放开麦克风，回来后再打开。
    if (!recorder) releaseWarmMicrophone()
    return
  }
  syncWarmMicrophone()
}

function toggleComposerVoice() {
  composerVoice.value = !composerVoice.value
  saveComposerVoice()
  // 切到语音：收起面板和键盘，麦克风立刻开始准备；切回键盘由监听释放麦克风。
  toolsOpen.value = false
  emojiVisible.value = false
  if (collabMenuVisible.value) toggleCollabMenu()
  dismissCurrentMentionTrigger()
  if (composerVoice.value) inputEl.value?.blur()
  syncWarmMicrophone({ request: true })
}

function onVoicePointerDown(event) {
  if (!voiceMode.value || recording.value || voicePreview.value ||
      (event.button !== undefined && event.button !== 0)) return
  event.preventDefault()
  holdPointerId = event.pointerId
  holdPointerStartY = event.clientY
  holdReleaseRequested = false
  holdActive.value = true
  holdCancel.value = false
  event.currentTarget?.setPointerCapture?.(event.pointerId)
  startRecording('hold')
}

function onVoicePointerMove(event) {
  if (event.pointerId !== holdPointerId) return
  holdCancel.value = event.clientY <= holdPointerStartY - 56
}

function finishVoiceHold(cancel = false, event = null) {
  if (holdPointerId !== null && event && event.pointerId !== holdPointerId) return
  holdCancel.value = Boolean(cancel || holdCancel.value)
  holdReleaseRequested = true
  holdActive.value = false
  event?.currentTarget?.releasePointerCapture?.(event.pointerId)
  holdPointerId = null
  if (recorder && recording.value) stopRecording(holdCancel.value)
}

function onVoicePointerUp(event) {
  finishVoiceHold(false, event)
}

function onVoicePointerCancel(event) {
  if (holdPointerId === null) return
  finishVoiceHold(true, event)
}

async function startRecording(mode = 'preview') {
  toolsOpen.value = false
  if (phoneComposer.value) emojiVisible.value = false
  const hold = mode === 'hold'
  recordingMode = hold ? 'hold' : 'preview'
  if (!sitePrefs.microphoneEnabled) {
    if (hold) resetHoldGesture()
    emit('notice', { message: '语音录制已关闭，请在「聊天设置」或「系统设置」中开启' })
    return
  }
  // 预热还在进行时等它完成，不另起一次申请。
  if (recorder || (microphoneBusy.value && !warmTask) || !props.conversation || !chatEnabled.value) {
    if (hold) resetHoldGesture()
    return
  }
  const view = recordButton.value?.ownerDocument.defaultView
  if (!view || view.closed) {
    if (hold) resetHoldGesture()
    return
  }
  const key = draftKey.value
  // 按住说话直接用语音模式下预热好的麦克风：按下那一刻即开始录。
  let stream = hold ? warmStream.value : null
  if (!isStreamLive(stream)) {
    warmStream.value = null
    try {
      stream = await (warmTask || acquireMicrophone(view))
      if (!stream) {
        if (hold) resetHoldGesture()
        return
      }
    } catch (error) {
      if (hold) resetHoldGesture()
      if (!composerUnmounted && !view.closed) emit('notice', error)
      return
    }
  }
  if (key !== draftKey.value || composerUnmounted || view.closed || !chatEnabled.value ||
      recordButton.value?.ownerDocument.defaultView !== view) {
    if (stream !== warmStream.value) stream.getTracks().forEach((track) => track.stop())
    if (hold) resetHoldGesture()
    return
  }
  // 开始录音时语音消息停止播放。
  voicePlayback.stop()
  recorderWindow = view
  recorderStream = stream
  recordingKey = key
  recorderChunks = []
  recordCancelled = false
  try {
    const mimeType = VOICE_MIME_TYPES.find((mime) => view.MediaRecorder.isTypeSupported?.(mime))
    recorder = mimeType ? new view.MediaRecorder(stream, { mimeType }) : new view.MediaRecorder(stream)
    recorder.ondataavailable = (event) => { if (event.data?.size) recorderChunks.push(event.data) }
    recorder.onstop = onRecorderStop
    recorder.onerror = () => {
      onRecorderCleanup()
      emit('notice', new Error('录音中断，请检查麦克风后重试'))
    }
    recorder.start()
  } catch {
    onRecorderCleanup()
    resetHoldGesture()
    emit('notice', new Error('无法开始录音，请重试'))
    return
  }
  if (hold && holdReleaseRequested) {
    // 手指按下时麦克风还没就绪、松开之后才拿到：不留任何录音。
    onRecorderCleanup()
    return
  }
  recordSeconds.value = 0
  recordStartedAt = performance.now()
  recording.value = true
  startRecordTimer()
  if (!hold) nextTick(() => stopRecordButton.value?.focus({ preventScroll: true }))
}

function updateRecordSeconds() {
  recordSeconds.value = Math.min(VOICE_MAX_SECONDS, Math.floor((performance.now() - recordStartedAt) / 1000))
}

function startRecordTimer() {
  clearRecordTimer?.()
  const view = chatWindowElement.value?.ownerDocument.defaultView ?? window
  const timer = view.setInterval(() => {
    updateRecordSeconds()
    if (recordSeconds.value >= VOICE_MAX_SECONDS) stopRecording(false)
  }, 1000)
  clearRecordTimer = () => view.clearInterval(timer)
}

// ---- 录音试听条：播放/暂停、取消、发送 ----
function toggleVoicePreview() {
  const preview = voicePreview.value
  if (!preview?.url) return
  if (!previewAudio) {
    const view = previewVoiceButton.value?.ownerDocument.defaultView ?? window
    previewAudio = new view.Audio(preview.url)
    previewAudio.addEventListener('ended', () => { previewPlaying.value = false })
    previewAudio.addEventListener('error', () => { previewPlaying.value = false })
  }
  if (previewPlaying.value) {
    previewAudio.pause()
    previewPlaying.value = false
    return
  }
  const audio = previewAudio
  audio.play().then(() => {
    if (previewAudio === audio) previewPlaying.value = true
  }).catch(() => {
    if (previewAudio === audio) previewPlaying.value = false
  })
}

function resetVoicePlayer() {
  previewAudio?.pause()
  previewAudio = null
  previewPlaying.value = false
}

function discardVoicePreview() {
  resetVoicePlayer()
  if (voicePreview.value?.url) URL.revokeObjectURL(voicePreview.value.url)
  voicePreview.value = null
}

function sendVoicePreview() {
  const preview = voicePreview.value
  if (!preview || !chatEnabled.value) return
  const file = new File([preview.blob], `voice-${Date.now()}.${preview.ext}`, { type: preview.mime || preview.blob.type })
  discardVoicePreview()
  emit('send-voice', { file, duration: preview.seconds })
}

function stopRecording(cancel) {
  if (!recorder || !recording.value) return
  recordCancelled = cancel
  updateRecordSeconds()
  recording.value = false
  try {
    recorder.stop()
  } catch {
    onRecorderCleanup()
  }
}

function onRecorderCleanup() {
  clearRecordTimer?.()
  clearRecordTimer = null
  recording.value = false
  if (recorder) {
    recorder.ondataavailable = null
    recorder.onstop = null
    recorder.onerror = null
  }
  // 预热中的麦克风留给下一次按住说话；临时申请的流录完即关。
  if (recorderStream !== warmStream.value) recorderStream?.getTracks().forEach((track) => track.stop())
  recorderStream = null
  recorder = null
  recorderWindow = null
  recorderChunks = []
  recordingKey = null
  holdActive.value = false
  if (voiceMode.value && !composerUnmounted) nextTick(() => syncWarmMicrophone())
}

function onRecorderStop() {
  const seconds = recordSeconds.value
  const current = recordingKey === draftKey.value && !composerUnmounted
  const cancelled = recordCancelled || !current
  const mime = recorder?.mimeType || recorderChunks[0]?.type || 'audio/webm'
  const blob = new Blob(recorderChunks, { type: mime })
  const format = mime.split(';', 1)[0].split('/')[1]
  const ext = format === 'mp4' ? 'm4a' : format === 'ogg' ? 'ogg' : 'webm'
  onRecorderCleanup()
  resetHoldGesture()
  if (cancelled) {
    if (current) nextTick(() => recordButton.value?.focus({ preventScroll: true }))
    return
  }
  if (seconds < 1 || !blob.size) {
    emit('notice', new Error('说话时间太短'))
    nextTick(() => recordButton.value?.focus({ preventScroll: true }))
    return
  }
  voicePreview.value = { url: URL.createObjectURL(blob), blob, seconds, ext, mime }
  nextTick(() => previewVoiceButton.value?.focus({ preventScroll: true }))
}

function onImagePicked(event) {
  const files = [...(event.target.files || [])]
  event.target.value = ''
  addStagedImages(files)
}

// ---- 视频消息（msgType=6）：选中即校验后直接上传发送（不进暂存区，与微信一致） ----
const VIDEO_MAX_BYTES = 500 * 1024 * 1024

const videoInputEl = ref(null)

function validateVideoFile(file) {
  const byType = /^video\//i.test(file.type)
  const byExt = /\.(mp4|webm|ogg|mov|mkv|avi)$/i.test(file.name)
  if (!byType && !byExt) {
    emit('notice', new Error('仅支持 mp4 / webm / mov / mkv / avi 视频'))
    return false
  }
  if (file.size > VIDEO_MAX_BYTES) {
    emit('notice', new Error('视频不能超过 500MB'))
    return false
  }
  return true
}

function onVideoPicked(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (file && chatEnabled.value && validateVideoFile(file)) emit('send-video', file)
}

function sendAlbum(files, byType) {
  if (composerUnmounted || !viewing.value || !chatEnabled.value || !draftKey.value) return
  if (files.some(file => !file.size || file.size > VIDEO_MAX_BYTES)) {
    emit('notice', new Error('请选择非空文件，单个文件最多 500 MB'))
    return
  }
  im.sendAlbum(files, mergeImages.value, byType).catch(error => emit('notice', error))
}

const stagedFilePreview = ref(null)
const attachmentInputEl = ref(null)
const attachmentTrigger = ref(null)
const stagedAttachments = ref([])
let attachmentStageId = 0

function onAttachmentsPicked(event) {
  const files = Array.from(event.target.files || [])
  event.target.value = ''
  stageFiles(files)
}

function stageFiles(files, fromClipboard = false) {
  if (!draftKey.value || isMuted.value || isArchived.value) return
  let rejection = ''
  const accepted = []
  for (const file of files) {
    const error = validateAttachmentFile(file)
    if (error) rejection ||= error
    else accepted.push(file)
  }
  const room = Math.max(0, ATTACHMENT_STAGE_MAX - stagedAttachments.value.length)
  stagedAttachments.value.push(...accepted.slice(0, room).map((file) => ({
    id: ++attachmentStageId, file,
    video: fromClipboard && /\.(mp4|webm|mov|mkv|avi|ogg)$/i.test(file.name) && !file.type.startsWith('audio/')
  })))
  if (rejection) emit('notice', new Error(rejection))
  else if (accepted.length > room) emit('notice', new Error(`一次最多发送 ${ATTACHMENT_STAGE_MAX} 个文件`))
}

function removeStagedAttachment(id) {
  stagedAttachments.value = stagedAttachments.value.filter((item) => item.id !== id)
  nextTick(() => (phoneComposer.value ? mobileToolTrigger() : attachmentTrigger.value)?.focus({ preventScroll: true }))
}

// 浏览器有时同时提供 files 和 items，只读取一份。普通文字沿用原生粘贴。
function onPaste(event) {
  const data = event.clipboardData || event.dataTransfer
  const original = data && pastedOriginal(data)
  const files = original ? [original] : clipboardFiles(data)
  if (!files.length) return
  event.preventDefault()
  if (!draftKey.value || isMuted.value || isArchived.value || recording.value || voicePreview.value || submitting.value) return
  const pictures = []
  const attachments = []
  for (const file of files) {
    if (canStagePicture(file) && pictures.length + stagedImages.value.length < STAGE_MAX) {
      pictures.push(file)
    } else attachments.push(file)
  }
  stageFiles(attachments, true)
  if (pictures.length) addStagedImages(pictures)
}

const hasContent = computed(() => Boolean(input.value.trim()) || stagedImages.value.length > 0 || stagedAttachments.value.length > 0)
const canSend = computed(() => chatEnabled.value && Boolean(draftKey.value) && !submitting.value && hasContent.value)

function parseTime(value) {
  const time = new Date(String(value || '').replace(' ', 'T')).getTime()
  return Number.isFinite(time) ? time : 0
}

function isMine(message) {
  return props.accountId != null && String(message.senderId) === String(props.accountId)
}

function showTime(index) {
  if (index === 0) return true
  return parseTime(props.messages[index]?.sendTime) - parseTime(props.messages[index - 1]?.sendTime) >= 5 * 60 * 1000
}

// 支持原生自适应高度时，由浏览器一次布局完成换行，避免每个字符反复写高度、读 scrollHeight。
const nativeInputSizing = globalThis.CSS?.supports?.('field-sizing', 'content')
function resizeInput() {
  if (nativeInputSizing) return
  const element = inputEl.value
  if (!element?.clientWidth) return
  element.style.height = 'auto'
  element.style.height = `${Math.min(element.scrollHeight, 132)}px`
}

let composerWidth = 0
useResizeObserver(inputEl, ([entry]) => {
  const width = entry.contentRect.width
  if (width === composerWidth) return
  composerWidth = width
  resizeInput()
})

async function submit() {
  if (!canSend.value) return
  const key = draftKey.value
  const { text: content, mentions } = publicMentionText(input.value, canUseGroupTools.value ? effectiveMentions() : trackedMentions)
  submitting.value = true
  try {
    // 写入 WebSocket 后清空编辑中的文字。未写入时保留草稿交还给用户。
    if (content) await props.deliverText({
      text: content, quote: quotedMessage.value, mentions: canUseGroupTools.value ? mentions : []
    })
    if (key !== draftKey.value || composerUnmounted || isArchived.value) return
    quotedMessage.value = null
    if (stagedImages.value.length) sendAlbum(stagedImages.value.map(item => item.file), false)
    for (const item of stagedAttachments.value) {
      if (item.video) emit('send-video', item.file)
      else emit('send-attachment', item.file, props.conversation.conversationId)
    }
    stagedAttachments.value = []
    toolsOpen.value = false
    if (phoneComposer.value) emojiVisible.value = false
    input.value = ''
    // 在组词期间直接点发送，v-model 会跳过对原生输入框的更新。
    if (phoneComposer.value && inputEl.value?.value) inputEl.value.value = ''
    trackedMentions = []
    mentionVisible.value = false
    clearStagedImages()
    nextTick(resizeInput)
  } catch (error) {
    if (key === draftKey.value) emit('notice', error)
  } finally {
    submitting.value = false
  }
}

function onKeydown(event) {
  if (event.defaultPrevented || event.shiftKey || event.altKey || event.ctrlKey || event.metaKey ||
      event.isComposing || event.keyCode === 229) return
  const picker = mentionVisible.value ? mentionPicker.value : commandVisible.value ? commandPicker.value : null
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    if (picker?.moveActive(event.key === 'ArrowDown' ? 1 : -1)) event.preventDefault()
    return
  }
  if (event.key !== 'Enter') return
  if (picker?.pickActive()) {
    event.preventDefault()
    return
  }
  if (touchInput.value) return
  event.preventDefault()
  submit()
}

function saveDraft(key) {
  if (!key) return
  const voice = voicePreview.value
  writeConversationDraft(key, {
    text: input.value,
    quote: quotedMessage.value,
    mentions: trackedMentions.slice(),
    images: stagedImages.value.map((item) => item.file),
    attachments: stagedAttachments.value.map(({ file, video }) => ({ file, video })),
    voice: voice && { blob: voice.blob, seconds: voice.seconds, ext: voice.ext, mime: voice.mime }
  })
}

watch(draftKey, (key, previousKey) => {
  saveDraft(previousKey)
  pinsExpanded.value = false
  const draft = readConversationDraft(key)
  input.value = draft?.text || ''
  emojiVisible.value = false
  mentionVisible.value = false
  mentionQuery.value = ''
  dismissedMentionAt.value = -1
  resetCommands()
  trackedMentions = restoreDraftMentions(input.value, draft?.mentions || [])
  quotedMessage.value = draft?.quote || null
  // 换会话后上一条语音不再继续播。
  voicePlayback.stop()
  if (recording.value) stopRecording(true)
  discardVoicePreview()
  clearStagedImages()
  stagedImages.value = (isArchived.value ? [] : draft?.images || []).map((file, index) => ({
    id: `restored-${index}`, file, preview: URL.createObjectURL(file)
  }))
  stagedFilePreview.value = null
  stagedAttachments.value = (isArchived.value ? [] : draft?.attachments || []).map(item => ({
    id: ++attachmentStageId, file: item.file || item, video: item.video
  }))
  if (!isArchived.value && draft?.voice) {
    voicePreview.value = { ...draft.voice, url: URL.createObjectURL(draft.voice.blob) }
  }
  nextTick(() => {
    resizeInput()
    // 移动端不自动聚焦：软键盘只在用户点击输入框时弹出
    focusIfDesktop(inputEl.value)
  })
}, { immediate: true })

watch(isArchived, (archived) => {
  if (!archived) return
  if (recording.value) stopRecording(true)
  discardVoicePreview()
  clearStagedImages()
  stagedFilePreview.value = null
  stagedAttachments.value = []
  emojiVisible.value = false
  mentionVisible.value = false
  collabMenuVisible.value = false
  document.removeEventListener('pointerdown', onCollabOutside)
})

watch([input, quotedMessage, voicePreview, () => stagedImages.value.length, () => stagedAttachments.value.length],
  () => saveDraft(draftKey.value), { flush: 'post' })

watch([viewing, () => props.windowMode], ([visible, mode], [, previousMode]) => {
  if (visible && mode === previousMode) return
  profileVisible.value = false
  readersMessageId.value = null
  stagedPreviewUrl.value = ''
  stagedFilePreview.value = null
  emojiVisible.value = false
  mentionVisible.value = false
})

watch(() => props.windowMode, (_, previousMode) => {
  // 系统小窗关闭时会释放麦克风，录音器的 stop 事件可能已无法送达。
  if (previousMode === 'pip' && recorderWindow && recorderWindow !== window) {
    onRecorderCleanup()
  } else if (recording.value) {
    startRecordTimer()
  }
  resetVoicePlayer()
}, { flush: 'post' })

function focusConversation() {
  conversationHeader.value?.focus({ preventScroll: true })
}

defineExpose({
  openProfile, focusConversation, preserveLayout, jumpToMessageRow, followOutgoing,
  microphonePermission, microphoneBusy, requestMicrophonePermission, recording, stopRecording
})
</script>

<style scoped>
.chat-readers__list {
  display: grid;
  max-height: min(54vh, 360px);
  margin: 0;
  padding: 0;
  overflow-y: auto;
  list-style: none;
}
.chat-readers__list li {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 10px;
  padding: 8px 2px;
  overflow-wrap: anywhere;
}
.chat-readers__list li + li { border-top: 1px solid var(--screen-border-hairline); }
.chat-readers__status { margin: 0; color: var(--screen-text-secondary); }

.chat-window__idle-tools { position:absolute; top:12px; right:16px; }
.chat-window { --conversation-width: 900px; display:flex;min-width:0;min-height:0;flex-direction:column;background:var(--portal-bg,var(--screen-bg-page)); }
.chat-window__header { position:relative;display:flex;min-height:65px;padding:8px clamp(12px,2.1vw,28px);align-items:center;gap:10px;border-bottom:1px solid var(--screen-border-hairline); }
.chat-window__title-pill,
.chat-window__header-actions, .chat-window__action-list:not([hidden]) { display:contents; }
.chat-window__channel-trace {
  position: absolute;
  inset: auto 0 -1px;
  display: none;
  height: 2px;
  background: linear-gradient(90deg, transparent, var(--screen-color-accent) 28%, transparent 78%);
  pointer-events: none;
  transform-origin: left;
}
.chat-window__back { display:none;width:44px;height:44px;flex:0 0 auto;place-items:center;color:var(--screen-text-regular);border-radius:50%; }
.chat-window__back:hover { background:var(--screen-bg-soft); }
.chat-window__identity { display:flex;min-width:0;flex:1;flex-direction:column; }
.chat-window__peer-avatar { display:grid;width:44px;height:44px;flex:0 0 auto;place-items:center;padding:0;border-radius:50%;overflow:visible;cursor:pointer; }
.chat-window__direct-avatar { display:grid;width:44px;height:44px;flex:0 0 auto;place-items:center; }
.chat-window__identity strong { overflow:hidden;font-size:15px;text-overflow:ellipsis;white-space:nowrap; }
.chat-window__identity-meta { display:flex;align-items:center;gap:6px;margin-top:2px;color:var(--screen-text-secondary);font-size:11px; container-type:inline-size; }
.chat-window__peer-titles { margin-top:3px; }
.chat-window__peer-handle { overflow:hidden;text-overflow:ellipsis;white-space:nowrap; }
.chat-window__typing { display:flex;align-items:center;color:var(--screen-color-primary);white-space:nowrap; }
.chat-window__typing-group { flex:0 1 auto;min-width:0; }
.chat-window__typing-text { min-width:0;overflow:hidden;text-overflow:ellipsis; }
.chat-window__typing-dots { display:inline-flex;flex:0 0 auto;margin-inline-start:4px; }
.chat-window__typing-dots i { width:3px;height:3px;margin:0 0 0 2px;background:currentColor;border-radius:50%; }
/* 副行放不下「人数说明 + 点名」两段时，点名顶替人数说明（停手即恢复），免得两段各被截一半都读不出来 */
@container (max-width:259px) {
  .chat-window__identity-meta:has(.chat-window__typing-group) > span:first-child { display:none; }
}
.chat-window__connection { display:inline-flex;flex:0 0 auto;align-items:center;gap:6px;padding:4px 9px;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border:1px solid transparent;border-radius:999px;font-size:10px; }
.chat-window__connection::before { width:5px;height:5px;flex:0 0 auto;border-radius:50%;background:currentColor;content:''; }
.chat-window__connection > span { min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap; }
.chat-window__music-btn,
.chat-window__search-btn,
.chat-window__group-manage { display:grid;width:44px;height:44px;flex:0 0 auto;place-items:center;color:var(--screen-text-secondary);background:var(--portal-surface,var(--screen-bg-card));border:1px solid var(--screen-border-hairline);border-radius:50%;cursor:pointer;transition:color var(--screen-transition-fast),border-color var(--screen-transition-fast); }
.chat-window__music-btn:hover,
.chat-window__search-btn:hover,
.chat-window__group-manage:hover { color:var(--screen-text-primary);border-color:var(--screen-border-hover); }
.chat-window__music-btn.is-playing { color:var(--portal-accent,var(--screen-color-primary)); }
.chat-window__connection.is-connected { color:var(--screen-color-success);background:var(--screen-color-success-soft); }
.chat-window__connection.is-connecting,.chat-window__connection.is-reconnecting { color:var(--screen-color-warning);background:var(--screen-color-warning-soft); }
/* 第一行留给置顶栏，展开列表和消息共用第二行。 */
.chat-window__history-area { position:relative;display:grid;grid-template-columns:minmax(0,1fr);grid-template-rows:auto minmax(0,1fr);min-height:0;flex:1;container:chat-history / size; }
.chat-window__messages { grid-area:2 / 1;min-width:0;min-height:0;padding:12px 0 18px;overflow:hidden auto;overscroll-behavior:contain;overflow-anchor:none; }
.chat-window__messages [role='log'] { width:100%;max-width:var(--conversation-width);margin-inline:auto; }
.chat-window .chat-window__history-area button.chat-window__latest { position:absolute;z-index:1;bottom:9px;inset-inline:0;width:max-content;margin-inline:auto;min-height:40px;background:var(--screen-bg-solid,var(--screen-bg-card));color:var(--screen-text-primary);box-shadow:var(--screen-shadow-subtle);white-space:nowrap; }
/* 注意：不要在这里加 scroll-behavior:smooth——CSS 层平滑会覆盖 scrollTo 的 behavior:'auto'，
   让"瞬移触底"变成动画，动画中途触顶误触发加载更早，把视图顶回中间。平滑仅由 scrollTo behavior 显式指定 */
.chat-window__history { display:flex;min-height:34px;align-items:center;justify-content:center;color:var(--screen-text-placeholder);font-size:10px; }
.chat-window__history button { min-height:34px;padding:0 12px;color:var(--screen-color-primary); }
.chat-window__loading { padding:30px;color:var(--screen-text-secondary);text-align:center; }
.chat-window__empty { display:grid;min-height:min(240px,38dvh);padding:22px;place-items:center;align-content:center;color:var(--screen-text-secondary);text-align:center; }
.chat-window__empty > span,.chat-window__welcome > span,.chat-window__welcome-mark > :is(button,span:not(.chat-window__welcome-wake)) { display:grid;width:56px;height:56px;place-items:center;color:var(--portal-accent,var(--screen-color-accent));background:var(--portal-soft,var(--screen-bg-soft));border-radius:50%; }
.chat-window__empty strong { margin-top:14px;color:var(--screen-text-primary);font-size:14px; }
.chat-window__composer { position:relative;width:100%;max-width:var(--conversation-width);flex:0 0 auto;margin-inline:auto;padding:7px 16px calc(16px + env(safe-area-inset-bottom, 0px)); }
/* 表情面板浮在输入框上方，靠左侧对齐（面板自身带卡片阴影与滚动） */
.chat-window__face-draft { max-height:68px;overflow:auto;padding:3px 10px;font-size:15px;line-height:28px;white-space:pre-wrap;overflow-wrap:anywhere;color:var(--screen-text-primary);border-bottom:1px solid var(--screen-border-color-light);--face-size:28px; }
.chat-window__emoji { width:min(486px,calc(100% - 32px));position:absolute;left:16px;bottom:calc(100% - 4px);z-index:20; }
/* @ 提及浮层：与表情面板同一挂点（二者互斥打开） */
.chat-window__mention { position:absolute;left:16px;bottom:calc(100% - 4px);z-index:21; }
/* 群协作菜单：贴着协作按钮上方弹出的轻量浮层（与表情面板同层）；
   底色/描边必须走主题 token（与表情/@浮层同款），写死 #fff 会在暗色主题下白块突兀 */
.chat-window__collab { --sliding-highlight-background:var(--screen-bg-soft);--sliding-highlight-radius:8px;position:absolute;left:16px;bottom:calc(100% - 4px);z-index:21;display:flex;flex-direction:column;gap:2px;min-width:220px;padding:6px;background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:10px;box-shadow:var(--screen-shadow-elevated); }
.chat-window__collab button { display:flex;align-items:center;gap:10px;padding:9px 10px;border-radius:8px;text-align:left;color:var(--screen-text-strong); }
.chat-window__collab button span { display:flex;flex-direction:column;gap:2px; }
.chat-window__collab button strong { font-size:13px; }
.chat-window__collab button small { color:var(--screen-text-muted);font-size:11px; }
.chat-window__tools { --sliding-highlight-background:var(--screen-color-primary-soft);--sliding-highlight-radius:50%;display:flex;width:100%;gap:2px;padding:0 3px 3px;border-bottom:1px solid var(--screen-border-hairline); }
.chat-window__tools button { display:grid;width:37px;height:34px;place-items:center;color:var(--screen-text-secondary);background:transparent;border:0;border-radius:50%;cursor:pointer;transition:background var(--screen-transition-fast),color var(--screen-transition-fast); }
.chat-window__tools button.is-active { color:var(--screen-color-primary);background:var(--screen-color-primary-soft); }
.chat-window__tools button:hover:not(:disabled) { color:var(--screen-color-primary); }
.chat-window__tools button:disabled { color:var(--screen-text-placeholder);cursor:not-allowed; }
.chat-window__input { display:flex;padding:7px;flex-direction:column;gap:6px;background:var(--portal-surface,var(--screen-bg-card));border:1px solid var(--screen-border-color);border-radius:17px;transition:border-color var(--screen-transition-fast),box-shadow var(--screen-transition-fast); }
.chat-window__input:focus-within { border-color:var(--screen-border-focus);box-shadow:0 0 0 2px var(--screen-focus-ring,rgba(26,26,26,.08)); }
.chat-window__input.is-disabled { background:var(--screen-bg-soft); }
.chat-window__input-row { display:flex;align-items:flex-end;gap:8px; }
.chat-window__attachments { display:flex;gap:6px;margin:0;padding:2px;overflow-x:auto;overscroll-behavior-inline:contain;list-style:none; }
.chat-window__attachment { display:flex;min-width:0;width:min(220px,90%);flex:0 0 auto;align-items:center;gap:8px;padding:4px 4px 4px 9px;border:1px solid var(--screen-border-hairline);border-radius:8px;background:var(--screen-bg-soft);color:var(--screen-text-secondary); }
.chat-window__attachment-copy { display:grid;min-width:0;flex:1;gap:2px; }
.chat-window__attachment-copy strong { overflow:hidden;color:var(--screen-text-primary);font-size:12px;text-overflow:ellipsis;white-space:nowrap; }
.chat-window__attachment-copy small { font-size:11px; }
.chat-window__attachment button { display:grid;width:32px;height:32px;flex:0 0 auto;place-items:center;border-radius:6px;cursor:pointer; }
.chat-window__attachment button:hover,.chat-window__attachment button:focus-visible { color:var(--screen-text-primary);background:var(--screen-bg-card); }
.chat-window__input-box { display:flex;flex:1;min-width:0;align-items:flex-end;gap:8px; }
/* 引用条 */
.chat-window__quote-bar { display:flex;align-items:center;gap:6px;margin:1px 1px 0;padding:5px 8px;background:var(--screen-bg-soft);border-left:2px solid var(--screen-color-primary);border-radius:5px; }
/* 引用条媒体缩略图（图片/视频首帧） */
.chat-window__quote-thumb { flex:0 0 auto;width:42px;height:42px;object-fit:cover;background:var(--screen-bg-soft);border-radius:5px; }
.chat-window__quote-text { flex:1;min-width:0;color:var(--screen-text-secondary);font-size:11px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis; }
.chat-window__quote-bar button { display:grid;flex:0 0 auto;width:20px;height:20px;place-items:center;color:var(--screen-text-secondary);background:transparent;border:0;border-radius:50%;cursor:pointer; }
.chat-window__quote-bar button:hover { color:var(--screen-color-danger);background:var(--screen-bg-card); }
/* 录音状态条（电脑端点按录音） */
.chat-window__recording { display:flex;min-height:38px;align-items:center;flex-wrap:wrap;gap:8px;color:var(--screen-text-primary);font-size:12px; }
.chat-window__recording-dot { display:inline-block;width:8px;height:8px;background:var(--screen-color-danger);border-radius:50%; }
.chat-window__recording-time { min-width:30px;font-variant-numeric:tabular-nums;font-weight:600; }
.chat-window__recording .chat-window__voice-cancel { margin-left:auto; }
/* 手机语音模式：输入位整条「按住 说话」 */
.chat-window__hold-to-talk { position:relative;display:flex;flex:1 1 0;min-width:0;min-height:44px;padding:0 12px;align-items:center;justify-content:center;user-select:none;-webkit-touch-callout:none;touch-action:none;color:var(--portal-text,var(--screen-text-primary));background:var(--portal-surface,var(--screen-bg-soft));border:0;border-radius:6px;font-size:15px;font-weight:650;white-space:nowrap;transition:background var(--screen-transition-fast),color var(--screen-transition-fast); }
.chat-window__hold-to-talk:disabled { opacity:.5; }
.chat-window__hold-to-talk.is-holding { background:var(--screen-text-primary);color:var(--screen-bg-card); }
.chat-window__hold-to-talk.is-cancel { background:var(--screen-color-danger);color:#fff; }
/* 按住说话浮层：音浪 + 计时，上方是上滑取消提示 */
.chat-window__hold-panel { position:absolute;left:0;right:0;bottom:calc(100% - 4px);z-index:22;display:flex;flex-direction:column;align-items:center;gap:10px;padding:0 16px 12px;pointer-events:none; }
.chat-window__hold-cancel { display:inline-flex;align-items:center;gap:5px;padding:5px 12px;color:var(--screen-text-secondary);background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:999px;font-size:12px;box-shadow:var(--screen-shadow-card); }
.chat-window__hold-card { display:flex;align-items:center;gap:10px;padding:14px 18px;color:var(--screen-text-primary);background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:16px;box-shadow:var(--screen-shadow-elevated);font-size:15px;font-variant-numeric:tabular-nums; }
.chat-window__hold-wave { width:3px;height:8px;background:var(--screen-color-danger);border-radius:2px;opacity:.5; }
.chat-window__hold-card.is-live .chat-window__hold-wave { opacity:1;animation:chat-hold-wave 900ms ease-in-out infinite;animation-delay:calc(var(--bar) * 90ms); }
.chat-window__hold-panel.is-cancel :is(.chat-window__hold-cancel,.chat-window__hold-card) { color:#fff;background:var(--screen-color-danger);border-color:transparent; }
.chat-window__hold-panel.is-cancel .chat-window__hold-wave { background:#fff; }
@keyframes chat-hold-wave { 50% { transform:scaleY(3); } }
@media (prefers-reduced-motion: reduce) {
  .chat-window__hold-card.is-live .chat-window__hold-wave { animation:none; }
}
/* 录音试听条：试听 / 时长提示 / 取消 / 发送 */
.chat-window__voice-preview { display:flex;min-height:38px;align-items:center;gap:9px;user-select:none; }
.chat-window__voice-play { display:flex;height:34px;padding:0 12px;align-items:center;gap:7px;color:var(--screen-text-primary);background:var(--screen-bg-soft);border:0;border-radius:17px;cursor:pointer; }
.chat-window__voice-play .app-icon { color:var(--screen-color-primary); }
.chat-window__voice-bar { width:3px;height:14px;background:var(--screen-color-primary);border-radius:2px;opacity:.7;transition:transform .2s ease; }
.chat-window__voice-bar:nth-of-type(2) { height:9px; }
.chat-window__voice-bar:nth-of-type(3) { height:17px; }
.chat-window__voice-play.is-playing .chat-window__voice-bar { opacity:1;animation:chat-voice-bar .72s ease-in-out infinite alternate; }
.chat-window__voice-play.is-playing .chat-window__voice-bar:nth-of-type(2) { animation-delay:-.24s; }
.chat-window__voice-play.is-playing .chat-window__voice-bar:nth-of-type(3) { animation-delay:-.48s; }
@keyframes chat-voice-bar { from { transform:scaleY(.45); } to { transform:scaleY(1.12); } }
@media (prefers-reduced-motion: reduce) {
  .chat-window__voice-play.is-playing .chat-window__voice-bar { animation:none; }
}
.chat-window__voice-duration { flex:1;min-width:0;color:var(--screen-text-primary);font-size:12px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis; }
.chat-window__voice-cancel { display:grid;min-height:32px;padding:0 13px;place-items:center;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border:0;border-radius:16px;font-size:12px;cursor:pointer; }
.chat-window__voice-cancel:hover { color:var(--screen-color-danger); }
.chat-window__voice-send { display:grid;min-height:32px;padding:0 16px;place-items:center;color:var(--screen-text-on-primary);background:var(--screen-gradient-brand);border:0;border-radius:16px;font-size:12px;font-weight:700;cursor:pointer; }
.chat-window__voice-send:hover { opacity:.92; }
.chat-window__voice-send:disabled { opacity:.6;cursor:not-allowed; }
.chat-window__composer-status { margin:0 0 6px;color:var(--screen-text-secondary);font-size:12px; }
/* 暂存图片区：横向滚动缩略图 + 右上角删除 */
.chat-window__staging { display:flex;align-items:center;gap:8px;padding:2px 1px 3px;overflow-x:auto; }
.chat-window__staging-item { position:relative;flex:0 0 auto;width:64px;height:64px;overflow:hidden;background:var(--screen-bg-soft);border:1px solid var(--screen-border-color-light);border-radius:8px;cursor:zoom-in;transition:border-color var(--screen-transition-fast); }
.chat-window__staging-item:hover { border-color:var(--screen-color-primary); }
/* 暂存图片大图预览（Teleport 到 body，同消息大图的暗背景样式） */
.chat-window__staging-item img { display:block;width:100%;height:100%;object-fit:cover; }
/* 删除角标：小而低调，hover/聚焦时才加深 */
.chat-window__staging-remove { position:absolute;top:2px;right:2px;display:grid;width:16px;height:16px;place-items:center;color:#fff;background:rgba(15,23,32,.45);border:0;border-radius:50%;cursor:pointer;opacity:.85;transition:opacity var(--screen-transition-fast),background var(--screen-transition-fast); }
.chat-window__staging-remove:hover { opacity:1;background:rgba(15,23,32,.8); }
.chat-window__staging-count { flex:0 0 auto;color:var(--screen-text-placeholder);font-size:10px; }
/* 合并/逐张发送：分段开关，贴在缩略图行尾（横向滚动时 sticky 不被挤出视野） */
.chat-window__stage-mode { --sliding-highlight-background:var(--screen-bg-card);--sliding-highlight-radius:999px;--sliding-selected-background:var(--screen-color-primary-soft);--sliding-selected-shadow:inset 0 0 0 1px var(--screen-color-primary);position:sticky;right:0;display:inline-flex;flex:0 0 auto;margin-left:auto;padding:2px;background:var(--screen-bg-soft);border:1px solid var(--screen-border-color-light);border-radius:999px; }
.chat-window__stage-mode button { min-height:24px;padding:0 10px;color:var(--screen-text-secondary);background:transparent;border:0;border-radius:999px;font-size:11px;cursor:pointer;white-space:nowrap;transition:background var(--screen-transition-fast),color var(--screen-transition-fast); }
.chat-window__stage-mode button:hover:not(.is-active) { color:var(--screen-text-primary); }
.chat-window__stage-mode button.is-active { color:var(--screen-text-primary);font-weight:650; }
.chat-window__stage-mode button:focus-visible { outline:2px solid var(--screen-color-primary);outline-offset:1px; }
.chat-window__input textarea { min-width:0;min-height:44px;max-height:132px;padding:10px 8px;flex:1;field-sizing:content;resize:none;color:var(--screen-text-primary);background:transparent;border:0;outline:0;font-size:15px;line-height:1.45; }
.chat-window .chat-window__input textarea:focus-visible { outline: 0; }
.chat-window__send { display:flex;min-width:82px;height:44px;padding:0 14px;align-items:center;justify-content:center;gap:6px;color:var(--screen-text-on-primary);background:var(--screen-color-primary);border-radius:999px;font-size:13px;font-weight:650;transition:background var(--screen-transition-fast); }
.chat-window__send:hover:not(:disabled) { background:var(--screen-color-primary-hover); }
.chat-window__send:disabled { color:var(--screen-text-secondary);background:var(--portal-soft,var(--screen-bg-soft));cursor:not-allowed; }
.chat-window__welcome { position:relative; display:grid;min-height:100%;padding:24px;place-items:center;align-content:center;color:var(--screen-text-secondary);text-align:center; }
.chat-window__welcome h2 { margin-top:20px;color:var(--screen-text-primary);font-family:var(--portal-serif,var(--screen-font-serif));font-size:clamp(25px,3.4vw,40px);font-weight:650;letter-spacing:-.035em;line-height:1.25; }
.chat-window__welcome p { max-width:430px;margin-top:10px;font-size:14px;line-height:1.65; }
.chat-window__recovery { margin-top:16px; }
.chat-window__welcome-mark { position: relative; }
.chat-window__welcome-wake { display: none; }
:where(html:not([data-portal-theme='porcelain'])) .chat-window__welcome-mark::before {
  position: absolute;
  inset: -11px;
  border: 1px solid var(--screen-color-accent);
  border-radius: 15px 12px 14px 10px;
  opacity: 0;
  pointer-events: none;
  content: '';
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__header,
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__input {
  background-image: var(--portal-paper-texture, none);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__header {
  background-color: var(--screen-bg-card);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__welcome {
  position: relative;
  isolation: isolate;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__welcome::before {
  position: absolute;
  z-index: -1;
  inset: 24% 8%;
  background-image: var(--portal-ink-wash, radial-gradient(ellipse at center, #504b371a, transparent 68%));
  mask-image: radial-gradient(ellipse at center, #000 24%, transparent 67%);
  pointer-events: none;
  content: '';
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__welcome > span,
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__welcome-mark > :is(button,span:not(.chat-window__welcome-wake)) {
  color: var(--screen-color-accent);
  background: var(--screen-color-accent-soft);
  border: 1px solid color-mix(in srgb, var(--screen-color-accent) 32%, var(--screen-bg-card));
  border-radius: 10px 8px 10px 5px;
}

html[data-portal-theme='porcelain'] .chat-window__welcome-mark > :is(button, span:not(.chat-window__welcome-wake)) {
  border: 1px solid var(--screen-border-hairline);
}

html:not([data-portal-theme='tech']) .chat-window__quote-bar {
  border-inline-start-color: var(--screen-color-accent);
}

html[data-portal-theme='tech'] .chat-window__header {
  position: relative;
  background: linear-gradient(90deg,
    color-mix(in srgb, var(--screen-color-accent) 13%, var(--screen-bg-page)),
    color-mix(in srgb, var(--screen-color-primary) 5%, var(--screen-bg-page)) 55%,
    var(--screen-bg-page));
  border-bottom-color: color-mix(in srgb, var(--screen-color-accent) 26%, var(--screen-border-hairline));
  box-shadow: 0 6px 24px -14px color-mix(in srgb, var(--screen-color-accent) 42%, transparent);
}

html[data-portal-theme='tech'] .chat-window__header::after {
  position: absolute;
  right: 0;
  bottom: -1px;
  left: 0;
  height: 1px;
  background: linear-gradient(90deg,
    transparent,
    color-mix(in srgb, var(--screen-color-accent) 75%, transparent) 30%,
    color-mix(in srgb, var(--screen-color-primary) 85%, transparent) 52%,
    transparent 78%);
  background-size: 220% 100%;
  pointer-events: none;
  content: '';
}

html[data-portal-theme='tech'] .chat-window__history-area {
  isolation: isolate;
}

.chat-window__tech-stage {
  display: none;
}

html[data-portal-theme='tech'] .chat-window__tech-stage {
  position: absolute;
  inset: 0;
  z-index: 0;
  display: block;
  overflow: hidden;
  pointer-events: none;
}

html[data-portal-theme='tech'] .chat-window__messages {
  position: relative;
  z-index: 1;
}

html[data-portal-theme='tech'] .chat-window__tech-grid {
  position: absolute;
  inset: -40px;
  background-image:
    linear-gradient(color-mix(in srgb, var(--screen-color-accent) 11%, transparent) 1px, transparent 1px),
    linear-gradient(90deg, color-mix(in srgb, var(--screen-color-accent) 11%, transparent) 1px, transparent 1px);
  background-size: 38px 38px;
  mask-image: radial-gradient(ellipse 84% 78% at 54% 46%, rgba(0, 0, 0, .92) 25%, transparent 90%);
  opacity: .58;
}

html[data-portal-theme='tech'] .chat-window__tech-orb {
  position: absolute;
  border-radius: 50%;
  /* 直接绘制柔光衰减，避免移动时对整片背景逐帧模糊。 */
  background: radial-gradient(closest-side,
    color-mix(in srgb, var(--orb-color) 21%, transparent),
    color-mix(in srgb, var(--orb-color) 14%, transparent) 38%,
    color-mix(in srgb, var(--orb-color) 4%, transparent) 72%,
    transparent);
}

html[data-portal-theme='tech'] .chat-window__tech-orb--a {
  top: -80px;
  right: 6%;
  width: 340px;
  height: 340px;
  --orb-color: var(--screen-color-accent);
  opacity: .55;
}

html[data-portal-theme='tech'] .chat-window__tech-orb--b {
  bottom: -95px;
  left: 4%;
  width: 300px;
  height: 300px;
  --orb-color: var(--screen-color-primary);
  opacity: .46;
}

html[data-portal-theme='tech'] .chat-window__tech-scanline {
  position: absolute;
  top: 0;
  right: 0;
  left: 0;
  height: 92px;
  background: linear-gradient(180deg,
    transparent,
    color-mix(in srgb, var(--screen-color-accent) 10%, transparent) 72%,
    color-mix(in srgb, var(--screen-color-accent) 34%, transparent) 97%,
    transparent);
  opacity: 0;
  transform: translateY(-110px);
  will-change: transform, opacity;
}

html[data-portal-theme='tech'] .chat-window__tech-particles {
  position: absolute;
  inset: 0;
}

html[data-portal-theme='tech'] .chat-window__tech-particles i {
  position: absolute;
  width: 3px;
  height: 3px;
  border-radius: 50%;
  background: color-mix(in srgb, var(--screen-color-accent) 85%, #fff);
  box-shadow: 0 0 10px color-mix(in srgb, var(--screen-color-accent) 85%, transparent);
  opacity: .45;
  will-change: transform, opacity;
}

html[data-portal-theme='tech'] .chat-window__tech-particles i:nth-child(1) { top: 18%; left: 12%; }
html[data-portal-theme='tech'] .chat-window__tech-particles i:nth-child(2) { top: 34%; left: 78%; width: 4px; height: 4px; }
html[data-portal-theme='tech'] .chat-window__tech-particles i:nth-child(3) { top: 58%; left: 26%; }
html[data-portal-theme='tech'] .chat-window__tech-particles i:nth-child(4) { top: 72%; left: 66%; width: 4px; height: 4px; }
html[data-portal-theme='tech'] .chat-window__tech-particles i:nth-child(5) { top: 44%; left: 49%; }
html[data-portal-theme='tech'] .chat-window__tech-particles i:nth-child(6) { top: 82%; left: 86%; }

html[data-portal-theme='tech'] .chat-window__connection {
  position: relative;
  border-color: color-mix(in srgb, currentColor 34%, transparent);
  background: color-mix(in srgb, currentColor 9%, transparent);
  border-radius: 6px;
}

html[data-portal-theme='tech'] .chat-window__connection::before { border-radius: 1px; transform: rotate(45deg); }
html[data-portal-theme='tech'] .chat-window__connection.is-connected::before {
  box-shadow: 0 0 10px color-mix(in srgb, currentColor 70%, transparent);
}

html[data-portal-theme='tech'] :is(.chat-window__search-btn, .chat-window__group-manage):hover {
  border-color: color-mix(in srgb, var(--screen-color-accent) 48%, transparent);
  box-shadow: 0 0 14px color-mix(in srgb, var(--screen-color-accent) 26%, transparent);
}

html[data-portal-theme='tech'] .chat-window__empty > span,
html[data-portal-theme='tech'] .chat-window__welcome > span,
html[data-portal-theme='tech'] .chat-window__welcome-mark > :is(button,span:not(.chat-window__welcome-wake)) {
  background: color-mix(in srgb, var(--screen-color-accent) 9%, var(--screen-bg-page));
  border: 1px solid color-mix(in srgb, var(--screen-color-accent) 37%, transparent);
  border-radius: 11px;
  box-shadow: 0 0 0 4px var(--screen-bg-page), 0 0 0 5px var(--screen-border-hairline);
}

html[data-portal-theme='tech'] .chat-window__input {
  position: relative;
  overflow: hidden;
  border-radius: 12px;
  border-color: color-mix(in srgb, var(--screen-color-accent) 26%, var(--screen-border-color));
  background: linear-gradient(180deg,
    color-mix(in srgb, var(--screen-color-accent) 6%, var(--portal-surface, var(--screen-bg-card))),
    var(--portal-surface, var(--screen-bg-card)));
  box-shadow:
    inset 0 1px 0 color-mix(in srgb, var(--screen-color-accent) 32%, transparent),
    0 8px 26px -18px color-mix(in srgb, var(--screen-color-accent) 55%, transparent);
}

html[data-portal-theme='tech'] .chat-window__input::before {
  position: absolute;
  top: 0;
  right: 0;
  left: 0;
  height: 2px;
  background: linear-gradient(90deg, transparent, var(--screen-color-accent), var(--screen-color-primary), transparent);
  background-size: 200% 100%;
  opacity: .42;
  pointer-events: none;
  content: '';
  transition: opacity 180ms ease;
}

html[data-portal-theme='tech'] .chat-window__input:focus-within {
  border-color: color-mix(in srgb, var(--screen-color-accent) 68%, transparent);
  box-shadow:
    inset 0 1px 0 color-mix(in srgb, var(--screen-color-accent) 52%, transparent),
    0 0 0 2px color-mix(in srgb, var(--screen-color-accent) 20%, transparent),
    0 0 24px -6px color-mix(in srgb, var(--screen-color-accent) 44%, transparent);
}

html[data-portal-theme='tech'] .chat-window__input:focus-within::before {
  opacity: 1;
}

html[data-portal-theme='tech'] .chat-window__send:not(:disabled) {
  position: relative;
  overflow: hidden;
  background: linear-gradient(135deg, var(--screen-color-primary), var(--screen-color-accent));
  box-shadow: 0 0 18px -4px color-mix(in srgb, var(--screen-color-accent) 65%, transparent);
}

html[data-portal-theme='tech'] .chat-window__send:not(:disabled)::after {
  position: absolute;
  inset: 0;
  background: linear-gradient(110deg, transparent 20%, rgba(255, 255, 255, .36) 50%, transparent 80%);
  transform: translateX(-120%);
  pointer-events: none;
  content: '';
}

html[data-portal-theme='tech'] .chat-window__send:not(:disabled):hover {
  box-shadow: 0 0 24px -2px color-mix(in srgb, var(--screen-color-accent) 82%, transparent);
}

@media (prefers-reduced-motion: no-preference) {
  .chat-window__welcome {
    animation: chat-ui-in var(--portal-motion-fast, 185ms) var(--portal-motion-ease, var(--screen-ease)) both;
  }

  html:not([data-ambient-inactive]) .chat-window__typing-dots { animation: chat-typing-blink 900ms ease-in-out 3; }
  @keyframes chat-typing-blink { 50% { opacity: .35; } }

  button.chat-window__latest { animation: chat-latest-in 320ms var(--screen-ease) backwards; }
  .chat-window__channel-trace { display: block; animation: chat-channel-mark 630ms var(--screen-ease) both; }
  html[data-portal-theme='tech'] .chat-window__channel-trace {
    background: linear-gradient(90deg, transparent 6%, var(--screen-color-accent) 58%, var(--screen-color-primary) 79%, transparent);
    animation-duration: 510ms;
  }
  .chat-window__recording-dot { animation: chat-recording-mark 680ms ease-out 3; }
  .chat-window__voice-preview { animation: chat-ui-in 290ms var(--screen-ease) backwards; }
  .chat-window__welcome-wake {
    position: absolute;
    inset: 0;
    display: block;
    border: 1px solid var(--screen-color-accent);
    border-radius: 10px;
    pointer-events: none;
    animation: chat-welcome-stamp 630ms ease-out both;
  }
  html[data-portal-theme='tech'] .chat-window__welcome-wake {
    animation: chat-welcome-lock 515ms var(--screen-ease) both;
  }
  html[data-portal-theme='porcelain'] .chat-window__welcome-wake {
    border-radius: 50%;
  }
  html:not([data-ambient-paused], [data-ambient-inactive], [data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__welcome-mark::before {
    animation: chat-welcome-breath 4.9s ease-out 160ms infinite;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__welcome-mark::before {
    border-radius: 12px;
    border-block-color: transparent;
    animation: chat-welcome-grid 4.4s ease-out 190ms infinite;
  }

  .chat-window__tools button,
  .chat-window__back,
  .chat-window__send,
  .chat-window__welcome-mark button,
  .chat-window__peer-avatar :deep(.pendant-avatar),
  .chat-window__peer-avatar :deep(.app-avatar) {
    transition: background-color 150ms ease, color 150ms ease, transform 160ms var(--screen-ease);
  }

  .chat-window__tools button:active:not(:disabled),
  .chat-window__back:active,
  .chat-window__send:active:not(:disabled),
  .chat-window__welcome-mark button:active,
  .chat-window__peer-avatar:active > * { transform: scale(.92); }

  .chat-window__peer-avatar:is(:hover,:focus-visible):not(:active) > * {
    transform: scale(1.08);
  }

  .chat-window__connection { transition: color 160ms ease, background-color 160ms ease, border-color 160ms ease; }
  .chat-window__connection.is-connected::before { animation: chat-signal-arrive 340ms ease-out; }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-window__welcome::before { animation: chat-ink-arrive 460ms ease-out backwards; }

  /* 科技主题常驻动态赛博光效（受 prefers-reduced-motion 与 data-ambient-paused 双重保护） */
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__header::after {
    animation: chat-tech-beam 6.4s linear infinite;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__tech-grid {
    animation: chat-tech-grid-drift 18s linear infinite;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__tech-orb--a {
    animation: chat-tech-orb-a 12s ease-in-out infinite alternate;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__tech-orb--b {
    animation: chat-tech-orb-b 14.5s ease-in-out infinite alternate;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__tech-scanline {
    animation: chat-tech-scanline 8.8s cubic-bezier(.4, 0, .2, 1) infinite;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__tech-particles i {
    animation: chat-tech-particle 6.2s ease-in-out infinite;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__tech-particles i:nth-child(2n) {
    animation-duration: 7.8s;
    animation-delay: -2.1s;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__tech-particles i:nth-child(3n) {
    animation-duration: 9.1s;
    animation-delay: -4.3s;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__connection.is-connected::before {
    animation: chat-tech-radar 2.8s ease-out infinite;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__input:focus-within::before {
    animation: chat-tech-beam 3.2s linear infinite;
  }
  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-window__send:not(:disabled)::after {
    animation: chat-tech-shimmer 4.2s ease-in-out infinite;
  }
}

@keyframes chat-tech-beam {
  0% { background-position: 180% 0; }
  100% { background-position: -40% 0; }
}

@keyframes chat-tech-grid-drift {
  from { transform: translate3d(0, 0, 0); }
  to { transform: translate3d(38px, 38px, 0); }
}

@keyframes chat-tech-orb-a {
  from { transform: translate3d(0, 0, 0) scale(1); opacity: .44; }
  to { transform: translate3d(-44px, 36px, 0) scale(1.16); opacity: .66; }
}

@keyframes chat-tech-orb-b {
  from { transform: translate3d(0, 0, 0) scale(1); opacity: .36; }
  to { transform: translate3d(48px, -32px, 0) scale(1.14); opacity: .58; }
}

@keyframes chat-tech-scanline {
  0% { transform: translateY(-120px); opacity: 0; }
  12% { opacity: .72; }
  62% { opacity: .55; }
  80%, 100% { transform: translateY(720px); opacity: 0; }
}

@keyframes chat-tech-particle {
  0%, 100% { transform: translate3d(0, 0, 0) scale(.85); opacity: .22; }
  50% { transform: translate3d(10px, -18px, 0) scale(1.35); opacity: .88; }
}

@keyframes chat-tech-radar {
  0% { box-shadow: 0 0 0 0 color-mix(in srgb, currentColor 70%, transparent); }
  70% { box-shadow: 0 0 0 8px transparent; }
  100% { box-shadow: 0 0 0 0 transparent; }
}

@keyframes chat-tech-shimmer {
  0%, 62% { transform: translateX(-130%); }
  100% { transform: translateX(130%); }
}

@keyframes chat-ui-in {
  from { opacity: 0; transform: translateY(5px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes chat-latest-in {
  from { opacity: .3; translate: 0 12px; }
}

@keyframes chat-channel-mark {
  0% { opacity: 0; scale: .1 1; }
  43% { opacity: 1; scale: 1; }
  100% { opacity: 0; scale: 1; }
}

@keyframes chat-recording-mark {
  from { outline: 1px solid var(--screen-color-danger); outline-offset: 0; }
  to { outline: 1px solid transparent; outline-offset: 6px; }
}

@keyframes chat-welcome-stamp {
  from { opacity: .9; scale: .85; }
  to { opacity: 0; scale: 1.65; }
}

@keyframes chat-welcome-lock {
  0% { opacity: .38; scale: .5 1; }
  40% { opacity: 1; }
  100% { opacity: 0; scale: 2 1; }
}

@keyframes chat-welcome-breath {
  0%, 40%, 100% { opacity: 0; scale: .79; }
  12% { opacity: .6; scale: 1; }
  32% { opacity: 0; scale: 1.34; }
}

@keyframes chat-welcome-grid {
  0%, 38%, 100% { opacity: 0; scale: 1 .6; }
  12% { opacity: .88; scale: 1 1.1; }
  27% { opacity: 0; scale: 1 1.36; }
}

@keyframes chat-signal-arrive {
  from { outline: 1px solid currentColor; outline-offset: 0; }
  to { outline: 1px solid transparent; outline-offset: 5px; }
}

@keyframes chat-ink-arrive {
  from { opacity: 0; scale: .9 .86; }
}

@media (max-width:767px) {
  .chat-window__back { display:grid;width:44px;height:44px; }
  .chat-window__header { min-height:58px;padding-inline:4px 8px;gap:4px; }
  .chat-window__identity strong { font-size:15px; }
  .chat-window__music-btn,
  .chat-window__search-btn,
  .chat-window__group-manage { width:44px;height:44px; }
  /* 手机端连接状态收敛为状态指示圆点，为会话标题和搜索/管理留足空间 */
  .chat-window__connection { padding:6px;max-width:none; }
  .chat-window__connection > span { position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%); }
  .chat-window__composer { padding:5px 12px calc(8px + env(safe-area-inset-bottom, 0px)); }
  .chat-window__emoji,.chat-window__mention { left:12px; }
  .chat-window__input { padding:5px; }
  .chat-window__tools { padding:0 1px 3px; flex-wrap:nowrap; overflow-x:auto; overscroll-behavior-x:contain; }
  .chat-window__tools button { flex-shrink:0; }
  .chat-window__identity-meta { overflow:hidden; white-space:nowrap; }
  .chat-window__identity-meta > span:first-child { overflow:hidden; text-overflow:ellipsis; }
  .chat-window__emoji,.chat-window__mention,.chat-window__collab { max-width:calc(100vw - 24px);max-height:50dvh;overflow:auto; }
  .chat-window__send { flex:0 0 auto;min-width:44px;width:44px;height:44px;padding:0; }
  .chat-window__send span { display:none; }
  .chat-window__recording,.chat-window__voice-preview { min-height:48px;padding:4px; }
}
@media (pointer: coarse) {
  .chat-window__tools button { width:44px;height:44px; }
  .chat-window__input textarea { min-height:44px;font-size:16px; }
  .chat-window__recording .chat-window__voice-cancel,
  .chat-window__recording .chat-window__voice-send,
  .chat-window__voice-preview .chat-window__voice-play,
  .chat-window__voice-preview .chat-window__voice-cancel,
  .chat-window__voice-preview .chat-window__voice-send { min-height:40px; }
}

.chat-window.is-floating { --group-pin-upward-height:56px;position:relative;flex:1;container-type:size; }
.chat-window__overlays { position:absolute;inset:0;z-index:30;overflow:hidden;border-radius:inherit;pointer-events:none; }
.chat-window.is-floating .chat-window__header { min-height:52px;padding:4px 8px;gap:4px; }
.chat-window.is-floating .chat-window__back { display:grid; }
.chat-window.is-floating .chat-window__peer-avatar { width:40px;height:40px; }
.chat-window.is-floating .chat-window__identity strong { font-size:14px; }
.chat-window.is-floating .chat-window__connection { padding:6px; }
.chat-window.is-floating .chat-window__connection > span { position:absolute;width:1px;height:1px;clip-path:inset(50%); }
.chat-window.is-floating .chat-window__messages { padding-block:4px 10px; }
.chat-window.is-floating :deep(.message-row) { padding-inline:8px; }
.chat-window.is-floating :deep(.message-row__line) { gap:6px; }
.chat-window.is-floating :deep(.message-row__body) { max-width:calc(100% - 44px); }
.chat-window.is-floating :deep(.message-row__placeholder),
.chat-window.is-floating :deep(.message-row__media-error) { min-width:min(140px,100%); }
.chat-window.is-floating .chat-window__composer { padding:4px 8px 8px; }
.chat-window.is-floating .chat-window__input { gap:4px;padding:4px;border-radius:12px; }
.chat-window.is-floating .chat-window__input textarea { max-height:clamp(44px,28cqh,108px); }
.chat-window.is-floating .chat-window__send { flex:0 0 auto;min-width:44px;width:44px;padding:0; }
.chat-window.is-floating .chat-window__send span { display:none; }
.chat-window.is-floating .chat-window__emoji,
.chat-window.is-floating .chat-window__mention { left:8px;max-width:calc(100% - 16px); }
.chat-window.is-floating :deep(.emoji-picker__pane),
.chat-window.is-floating :deep(:is(.mention-picker__list,.command-picker__list)) { max-height:clamp(64px,calc(100cqh - 188px),220px); }

/* 群消息导航始终保持命中区固定，不继承全站按钮和头像的缩放。 */
.chat-window :deep(:is(.group-announcement-bar,.group-pin-bar__toggle,.group-pin-list__jump):is(:hover,:active,:focus-visible)),
.chat-window .group-pin-bar :deep(button:is(:hover,:active,:focus-visible) .app-avatar) {
  transform: none;
  scale: none;
  translate: none;
}

@media (max-width: 359px) {
  .chat-window__connection { position:absolute; top:8px; left:72px; padding:2px; }
  .chat-window__identity strong { font-size:14px; }
  .chat-window__header:has(.chat-window__music-btn) .chat-window__peer-avatar { width:34px; }
  .chat-window__header:has(.chat-window__music-btn) .chat-window__peer-avatar :deep(.pendant-avatar),
  .chat-window__header:has(.chat-window__music-btn) .chat-window__peer-avatar :deep(.app-avatar) {
    width: 30px !important;
    height: 30px !important;
  }
}

/* 手机把输入栏和展开区域放在同一列，面板占用布局高度，不遮挡最后一条消息。 */
@media (max-width: 767px), (pointer: coarse) and (max-height: 767px) {
  .chat-window:not(.is-floating) .chat-window__header {
    flex: none; min-height: 52px; padding: 4px; gap: 2px; background: var(--portal-surface);
  }
  .chat-window__identity { margin-inline-start: 5px; }
  .chat-window__identity strong { font-size: 16px; }
  .chat-window__identity-meta { font-size: 12px; margin: 0; }
  .chat-window__identity-meta :deep(.im-presence) { border: 0; background: transparent; font-weight: 400; padding: 0; }
  .chat-window__header :is(.chat-window__search-btn,.chat-window__back) svg { width: 20px; height: 20px; }
  .chat-window__header :is(.chat-window__search-btn,.chat-window__group-manage,.chat-window__music-btn) {
    background: transparent; border: 0; box-shadow: none;
  }
  .chat-window__header .chat-window__connection.is-connected { position: absolute; clip-path: inset(50%); }
  .chat-window:not(.is-floating) .chat-window__composer {
    display: flex; flex-direction: column;
    padding: 3px 4px calc(3px + env(safe-area-inset-bottom, 0px));
    background: var(--portal-bg); border-top: 1px solid var(--portal-border);
  }
  .chat-window:not(.is-floating) .chat-window__emoji {
    position: relative; inset: auto; order: 2; margin-top: 5px; width: 100%; max-width: none; max-height: none;
    background: var(--portal-surface); border: 0; border-top: 1px solid var(--portal-border);
    border-radius: 0; box-shadow: none; overflow: hidden;
  }
  .chat-window__extra {
    position: absolute; inset: 0 0 auto auto; display: flex; align-items: center; justify-content: center;
    width: 68px; height: 45px; gap: 4px; border-bottom: 1px solid var(--screen-border-color-light);
    font-size: 13px; color: var(--portal-text);
  }
  .chat-window:not(.is-floating) .chat-window__emoji :deep(.emoji-picker__pane) { max-height: min(30dvh, 220px); padding: 4px; }
  .chat-window:not(.is-floating) .chat-window__emoji :deep(.emoji-picker__grid--emoji) { grid-template-columns: repeat(auto-fill, minmax(44px, 1fr)); }
  .chat-window:not(.is-floating) .chat-window__emoji :deep(.emoji-picker__grid--emoji button) { min-height: 44px; font-size: 24px; }
  .chat-window:not(.is-floating) .chat-window__input,
  .chat-window:not(.is-floating) .chat-window__input:focus-within {
    padding: 0; gap: 4px; border: 0; box-shadow: none; background: transparent; border-radius: 0;
  }
  .chat-window__input::before { display: none; }
  .chat-window__input-row, .chat-window__input-box { gap: 0; }
  .chat-window:not(.is-floating) .chat-window__input textarea {
    width: 0; min-height: 36px; max-height: clamp(36px, 23dvh, 102px); font-size: 16px; line-height: 22px;
    padding: 7px 10px; margin-block: 4px; background: var(--portal-surface); border-radius: 6px; overflow-y: auto;
    box-shadow: inset 0 0 0 1px var(--portal-hairline, var(--portal-border)); caret-color: var(--portal-accent);
  }
  .chat-window__quick { display: grid; place-items: center; flex: 0 0 44px; height: 44px; color: var(--portal-text); }
  /* 「按住 说话」与同一位置的输入框同宽同形；按住时反色，进入取消区转红 */
  .chat-window:not(.is-floating) .chat-window__hold-to-talk {
    height: 36px; margin-block: 4px; font-size: 16px; font-weight: 550;
    box-shadow: inset 0 0 0 1px var(--portal-hairline, var(--portal-border));
  }
  .chat-window:not(.is-floating) .chat-window__hold-to-talk.is-holding { box-shadow: none; }
  .chat-window__more[aria-expanded=true] svg { transform: rotate(45deg); }
  .chat-window__quick:active, .chat-window__extra:active { color: var(--portal-accent); }
  .chat-window__quick:disabled { opacity: .43; }
  /* 视觉高度 32px，点击区域保留整行 44px。 */
  .chat-window:not(.is-floating) .chat-window__input-box .chat-window__send {
    width: auto; padding-inline-end: 5px; border-radius: 0; background: transparent; box-shadow: none;
  }
  .chat-window:not(.is-floating) .chat-window__send::after { display: none; }
  .chat-window:not(.is-floating) .chat-window__send span {
    display: grid; place-items: center; min-width: 50px; min-height: 32px; padding-inline: 8px; border-radius: 6px;
    font-size: 15px; font-weight: 550; line-height: 1.2; white-space: nowrap;
    color: var(--portal-accent-on, var(--screen-text-on-primary)); background: var(--portal-accent);
  }
  html[data-portal-theme='porcelain'] .chat-window:not(.is-floating) .chat-window__send span {
    background: #00855b; color: white;
  }
  .chat-window__send:active span { filter: brightness(.9); }
  .chat-window:not(.is-floating) .chat-window__send:disabled { opacity: .52; }
  .chat-window:not(.is-floating) .chat-window__tools {
    --sliding-highlight-background: transparent;
    order: 1; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px 4px;
    border: 0; border-top: 1px solid var(--portal-border); padding: 12px 6px 9px;
    max-height: 36dvh; overflow-y: auto; overscroll-behavior: contain;
  }
  .chat-window:not(.is-floating) .chat-window__tools button {
    width: 100%; height: auto; gap: 6px; color: var(--portal-text); font-size: 12px; border-radius: 12px;
  }
  .chat-window:not(.is-floating) .chat-window__tools button svg { box-sizing: content-box; padding: 13px; background: var(--portal-soft); border-radius: 15px; }
  .chat-window:not(.is-floating) .chat-window__tools button:active svg { color: var(--portal-accent); background: var(--portal-accent-soft); }
  .chat-window__tools button:disabled { opacity: .45; }
  .chat-window__tools button:focus-visible { outline-offset: -2px; }
  .chat-window__staging { max-height: 22dvh; overflow: auto; }
}
@media (max-width: 767px) and (prefers-reduced-motion: no-preference) {
  .chat-window__tools { animation: tools-enter 150ms ease-out; }
  @keyframes tools-enter { from { opacity: 0; transform: translateY(8px); } }
}
.chat-window__bot-pill {
  display: inline-flex;
  align-items: center;
  margin-left: 6px;
  padding: 1px 7px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--portal-accent) 14%, transparent);
  color: var(--portal-accent);
  font-size: 10px;
  font-weight: 700;
  vertical-align: middle;
}
.chat-window__bot-starters {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 8px 18px 14px;
}
.chat-window__bot-chip {
  padding: 6px 12px;
  border-radius: 999px;
  border: 1px solid var(--portal-border);
  background: var(--portal-surface, var(--screen-bg-card));
  color: var(--portal-text);
  font-size: 12px;
  cursor: pointer;
  transition: border-color 0.16s ease, color 0.16s ease;
}
.chat-window__bot-chip:hover {
  border-color: var(--portal-accent);
  color: var(--portal-accent);
}
</style>
