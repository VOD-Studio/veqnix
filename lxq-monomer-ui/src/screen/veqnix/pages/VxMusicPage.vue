<template>
  <div v-swipe-tabs="'.music-page__tabs'" class="vx-page vx-music-page" :class="{ 'has-mini': Boolean(player.currentTrack || player.publicEnabled) }">
    <VxTopBar mode="detail" title="云音乐" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass
          tag="button"
          type="button"
          kind="thin"
          class="vx-top-icon-btn vx-tap"
          :radius="22"
          :aria-label="searchOpen ? '关闭搜索' : '搜索歌曲'"
          @click="toggleSearch"
        >
          <VxIcon :name="searchOpen ? 'x' : 'search'" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 内联搜索框（支持单曲 / 歌单切换，16px 输入防缩放） -->
    <form v-if="searchOpen" class="vx-music-search" role="search" @submit.prevent="runSearch(true)">
      <VxIcon name="search" :size="18" class="vx-ms-ic" />
      <input
        ref="searchInputRef"
        v-model.trim="keyword"
        type="search"
        enterkeyhint="search"
        placeholder="搜歌曲、歌手或歌单"
        aria-label="搜索音乐"
        class="vx-ms-input"
      />
      <select v-model="searchType" class="vx-ms-type" aria-label="搜索类型" @change="keyword && runSearch(true)">
        <option value="song">单曲</option>
        <option value="playlist">歌单</option>
      </select>
      <button v-if="keyword" type="button" class="vx-ms-clear" aria-label="清除关键词" @click="clearSearch">
        <VxIcon name="x" :size="16" />
      </button>
    </form>

    <!-- 服务不可用 / 错误提示 -->
    <VxStateView
      v-if="serviceState === 'disabled'"
      icon="music"
      :icon-size="140"
      title="云音乐暂未开放"
      desc="稍后再来看看"
    />
    <VxStateView
      v-else-if="serviceState === 'error'"
      icon="music"
      :icon-size="140"
      title="暂时无法加载云音乐"
      desc="请检查网络连接后重试"
      primary-label="重试"
      @primary="loadPage"
    />

    <template v-else>
      <!-- 正在播放迷你卡（含音浪与柔光动画，遵循 ambient-paused / reduced-motion） -->
      <div v-if="player.currentTrack" class="vx-card vx-now-card">
        <div class="vx-now-glow" :class="{ 'is-running': player.playing }" aria-hidden="true"></div>
        <img
          v-if="player.currentTrack.cover"
          :src="imageVariant(player.currentTrack.cover, 's')"
          alt=""
          class="vx-now-cov"
          referrerpolicy="no-referrer"
        />
        <div v-else class="vx-now-cov vx-track-ph"><VxGlassIcon name="music" :size="26" /></div>
        <button type="button" class="vx-now-copy vx-tap" @click="router.push({ path: '/music', query: { player: '1' } })">
          <strong class="vx-row-title vx-ellipsis">{{ player.currentTrack.title }}</strong>
          <span class="vx-caption vx-ellipsis">{{ player.currentTrack.artist || '云音乐' }}</span>
        </button>
        <span v-if="player.playing" class="music-now__levels is-visible" aria-hidden="true">
          <i></i><i></i><i></i>
        </span>
        <button
          type="button"
          class="vx-now-play music-now__play vx-tap"
          :aria-label="player.playing ? '暂停' : '播放'"
          @click="player.togglePlay()"
        >
          <VxIcon :name="player.playing ? 'pause' : 'play'" :size="18" />
        </button>
      </div>

      <!-- 分类分段：发现 / 我的 / 搜索结果 -->
      <nav class="vx-chips music-page__tabs" role="tablist" aria-label="音乐分类">
        <button
          v-for="t in musicTabs"
          :key="t.key"
          type="button"
          role="tab"
          class="vx-chip is-card"
          :aria-selected="activeTab === t.key"
          :class="{ 'is-active': activeTab === t.key }"
          @click="activeTab = t.key"
        >
          {{ t.label }}
        </button>
      </nav>

      <!-- 音乐平台账号状态卡 -->
      <section v-if="auth.isLoggedIn && account && (activeTab === 'discover' || (activeTab === 'mine' && account.bound))" class="vx-music-sec">
        <button type="button" class="vx-card vx-acct-card vx-tap" @click="accountSheet = true">
          <VxAvatar v-if="account.bound && account.avatarUrl" :src="account.avatarUrl" :name="account.nickname || '音乐'" :size="42" />
          <VxGlassIcon v-else name="music" :size="42" />
          <div class="vx-track-copy">
            <strong class="vx-row-title">
              {{ account.bound ? (account.nickname || `已绑定${account.providerName || '音乐账号'}`) : `绑定${account.providerName || '音乐平台'}账号` }}
            </strong>
            <span class="vx-caption">
              {{ account.bound ? (loginExpired ? '登录已失效，点此重新扫码' : '已同步歌单与每日推荐') : '扫码解锁每日推荐、我的歌单与会员曲目' }}
            </span>
          </div>
          <VxIcon name="chevron-right" :size="18" class="vx-sub-ic" />
        </button>
      </section>

      <!-- ==================== 搜索结果 ==================== -->
      <div v-if="activeTab === 'mine' || (!auth.isLoggedIn && activeTab === 'discover')" class="library-tabs">
        <button class="vx-btn-soft" @click="library = '最近播放'">最近播放</button>
        <button class="vx-btn-soft" @click="library = '收藏歌单'">收藏歌单</button>
        <button v-if="auth.isLoggedIn" class="vx-btn-soft" @click="openLikes">我喜欢</button>
      </div>
      <section v-if="activeTab === 'search'" class="vx-music-sec">
        <div v-if="searching && searchOffset === 0" class="vx-skel-col">
          <div v-for="i in 5" :key="i" class="vx-skel" style="height: 58px; border-radius: 18px;"></div>
        </div>
        <div v-else-if="searchError && searchOffset === 0" class="vx-card vx-retry-row">
          <span class="vx-callout" style="color: var(--sub);">{{ searchError }}</span>
          <button type="button" class="vx-btn-soft sm" @click="runSearch(true)">重试搜索</button>
        </div>
        <template v-else-if="searchType === 'playlist'">
          <p v-if="!searchPlaylists.length" class="vx-callout vx-empty-hint">没找到相关歌单，换个词试试</p>
          <div v-else class="vx-pl-grid">
            <button
              v-for="pl in searchPlaylists"
              :key="pl.id"
              type="button"
              class="vx-pl-card vx-tap"
              @click="openPlaylistSheet(pl)"
            >
              <div class="vx-pl-cov">
                <img v-if="pl.cover" :src="imageVariant(pl.cover)" alt="" loading="lazy" referrerpolicy="no-referrer" />
                <div v-else class="vx-stack-ph"><VxGlassIcon name="music" :size="40" /></div>
              </div>
              <div class="vx-row-title vx-ellipsis">{{ pl.name }}</div>
              <div class="vx-caption">{{ pl.trackCount != null ? `${pl.trackCount} 首` : (pl.creator || '歌单') }}</div>
            </button>
          </div>
        </template>
        <template v-else>
          <p v-if="!searchSongs.length" class="vx-callout vx-empty-hint">没找到相关歌曲，换个词试试</p>
          <div v-else class="vx-track-list">
            <div
              v-for="s in searchSongs"
              :key="s.id"
              class="vx-track-row"
              :class="{ 'is-playing': String(player.currentTrack?.id) === String(s.id), 'is-disabled': s.playable === false }"
            >
              <button
                type="button"
                class="vx-track-main vx-tap"
                :disabled="s.playable === false"
                @click="playSongAndOpen(s, searchSongs)"
              >
                <img v-if="s.cover" :src="imageVariant(s.cover, 's')" alt="" class="vx-track-cov" loading="lazy" referrerpolicy="no-referrer" />
                <div v-else class="vx-track-cov vx-track-ph"><VxGlassIcon name="music" :size="24" /></div>
                <div class="vx-track-copy">
                  <div class="vx-track-title-line">
                    <strong class="vx-row-title vx-ellipsis">{{ s.title }}</strong>
                    <span v-if="s.access === 'vip'" class="vx-access-badge">VIP</span>
                    <span v-else-if="s.access === 'paid'" class="vx-access-badge">付费</span>
                  </div>
                  <span class="vx-caption vx-ellipsis">{{ trackSubtitle(s) }}</span>
                </div>
              </button>
              <button
                v-if="s.artists?.[0]?.id"
                type="button"
                class="vx-track-sub-btn vx-tap"
                :aria-label="`查看歌手 ${s.artists[0].name}`"
                @click="openArtistSheet(s.artists[0])"
              >
                <VxIcon name="user" :size="16" />
              </button>
              <button
                v-if="account?.bound"
                type="button"
                class="vx-track-sub-btn vx-tap"
                :class="{ 'is-liked': player.likedSet.has(String(s.id)) }"
                :aria-label="player.likedSet.has(String(s.id)) ? '取消喜欢' : '喜欢'"
                @click="player.toggleLike(s.id)"
              >
                <VxIcon name="heart" :size="17" />
              </button>
                <button type="button" class="vx-track-sub-btn" :aria-label="s.title + '更多操作'" @click="actionTrack = s">•••</button>
            </div>
          </div>
        </template>

        <button
          v-if="searchHasMore && !searching"
          type="button"
          class="vx-btn-soft lg vx-load-more-btn"
          @click="runSearch(false)"
        >
          加载更多
        </button>
      </section>

      <!-- ==================== 我的（我的歌单 + 每日推荐） ==================== -->
      <section v-else-if="activeTab === 'mine'" class="vx-music-sec">
        <div v-if="!account?.bound" class="vx-card vx-bind-guide">
          <p class="vx-callout" style="margin: 0 0 12px; color: var(--sub);">
            绑定{{ account?.providerName || '音乐平台' }}账号后，这里会同步你的歌单、红心收藏与个性化每日推荐。
          </p>
          <button type="button" class="vx-btn-solid" style="width: 100%;" @click="accountSheet = true">
            扫码绑定账号
          </button>
        </div>

        <template v-else>
          <section v-if="myPlaylists.length" class="vx-music-sec">
            <h2 class="vx-section-title">我的歌单</h2>
            <div class="vx-pl-strip">
              <button
                v-for="pl in myPlaylists"
                :key="pl.id"
                type="button"
                class="vx-pl-card vx-tap"
                @click="openPlaylistSheet(pl)"
              >
                <div class="vx-pl-cov">
                  <img v-if="pl.cover" :src="imageVariant(pl.cover)" alt="" loading="lazy" referrerpolicy="no-referrer" />
                  <div v-else class="vx-stack-ph"><VxGlassIcon name="music" :size="40" /></div>
                </div>
                <div class="vx-row-title vx-ellipsis">{{ pl.name }}</div>
                <div class="vx-caption">{{ pl.trackCount != null ? `${pl.trackCount} 首` : '我的歌单' }}</div>
              </button>
            </div>
          </section>

          <section class="vx-music-sec">
            <div class="vx-sec-head">
              <h2>每日推荐</h2>
              <button v-if="dailySongs.length" type="button" @click="playSongAndOpen(dailySongs[0], dailySongs)">
                播放全部 <VxIcon name="chevron-right" :size="16" />
              </button>
            </div>
            <div v-if="dailySongs.length" class="vx-track-list">
              <div
                v-for="s in dailySongs"
                :key="s.id"
                class="vx-track-row"
                :class="{ 'is-playing': String(player.currentTrack?.id) === String(s.id), 'is-disabled': s.playable === false }"
              >
                <button
                  type="button"
                  class="vx-track-main vx-tap"
                  :disabled="s.playable === false"
                  @click="playSongAndOpen(s, dailySongs)"
                >
                  <img v-if="s.cover" :src="imageVariant(s.cover, 's')" alt="" class="vx-track-cov" loading="lazy" referrerpolicy="no-referrer" />
                  <div v-else class="vx-track-cov vx-track-ph"><VxGlassIcon name="music" :size="24" /></div>
                  <div class="vx-track-copy">
                    <div class="vx-track-title-line">
                      <strong class="vx-row-title vx-ellipsis">{{ s.title }}</strong>
                      <span v-if="s.access === 'vip'" class="vx-access-badge">VIP</span>
                      <span v-else-if="s.access === 'paid'" class="vx-access-badge">付费</span>
                    </div>
                    <span class="vx-caption vx-ellipsis">{{ trackSubtitle(s) }}</span>
                  </div>
                </button>
                <button
                  type="button"
                  class="vx-track-sub-btn vx-tap"
                  :class="{ 'is-liked': player.likedSet.has(String(s.id)) }"
                  :aria-label="player.likedSet.has(String(s.id)) ? '取消喜欢' : '喜欢'"
                  @click="player.toggleLike(s.id)"
                >
                  <VxIcon name="heart" :size="17" />
                </button>
                <button type="button" class="vx-track-sub-btn" :aria-label="s.title + '更多操作'" @click="actionTrack = s">•••</button>
              </div>
            </div>
            <p v-else class="vx-callout vx-empty-hint">今日推荐暂不可用</p>
          </section>
        </template>
      </section>

      <!-- ==================== 发现主视图 ==================== -->
      <template v-else>
        <div v-if="loading" class="vx-skel-col">
          <div class="vx-skel" style="height: 192px; border-radius: 28px;"></div>
          <div class="vx-skel" style="height: 168px; border-radius: 22px; margin-top: 22px;"></div>
        </div>

        <template v-else>
          <!-- 主角卡：已绑定展示每日推荐，未绑定明确展示新歌速递（不再伪装成每日推荐） -->
          <div class="vx-daily-hero">
            <img v-if="heroCover" :src="imageVariant(heroCover)" alt="" referrerpolicy="no-referrer" class="daily-photo" />
            <div class="vx-daily-date">{{ todayLabel }}</div>
            <div class="vx-daily-left">
              <strong>{{ isDailyMode ? '每日推荐' : '新歌速递' }}</strong>
              <span>{{ heroPool.length }} 首</span>
            </div>
            <button type="button" class="vx-daily-play vx-tap" :disabled="!heroPool.length" :aria-label="'播放 ' + heroPool.length + ' 首'" @click="playHeroAll">
              <VxIcon name="play" :size="20" />
            </button>
          </div>

          <!-- 推荐歌单横滑 -->
          <section v-if="recommend.length" class="vx-music-sec">
            <div class="recommend-heading">
              <h2 class="vx-section-title">推荐歌单</h2>
              <button class="vx-btn-text" type="button" aria-label="更多推荐歌单" @click="library = '推荐歌单'">更多 ›</button>
            </div>
            <div class="vx-pl-strip">
              <button
                v-for="pl in recommend"
                :key="pl.id"
                type="button"
                class="vx-pl-card vx-tap"
                @click="openPlaylistSheet(pl)"
              >
                <div class="vx-pl-cov">
                  <img v-if="pl.cover" :src="imageVariant(pl.cover)" alt="" loading="lazy" referrerpolicy="no-referrer" />
                  <div v-else class="vx-stack-ph"><VxGlassIcon name="music" :size="40" /></div>
                </div>
                <div class="vx-row-title vx-ellipsis">{{ pl.name }}</div>
                <div class="vx-caption">{{ pl.trackCount != null ? `${pl.trackCount} 首` : (pl.creator || '精选歌单') }}</div>
              </button>
            </div>
          </section>

          <!-- 新歌速递单曲列表 -->
          <section v-if="newSongs.length" class="vx-music-sec">
            <h2 class="vx-section-title">新歌速递</h2>
            <div class="vx-track-list">
              <div
                v-for="s in newSongs.slice(0, 12)"
                :key="s.id"
                class="vx-track-row"
                :class="{ 'is-playing': String(player.currentTrack?.id) === String(s.id), 'is-disabled': s.playable === false }"
              >
                <button
                  type="button"
                  class="vx-track-main vx-tap"
                  :disabled="s.playable === false"
                  @click="playSongAndOpen(s, newSongs)"
                >
                  <img v-if="s.cover" :src="imageVariant(s.cover, 's')" alt="" class="vx-track-cov" loading="lazy" referrerpolicy="no-referrer" />
                  <div v-else class="vx-track-cov vx-track-ph"><VxGlassIcon name="music" :size="24" /></div>
                  <div class="vx-track-copy">
                    <div class="vx-track-title-line">
                      <strong class="vx-row-title vx-ellipsis">{{ s.title }}</strong>
                      <span v-if="s.access === 'vip'" class="vx-access-badge">VIP</span>
                      <span v-else-if="s.access === 'paid'" class="vx-access-badge">付费</span>
                    </div>
                    <span class="vx-caption vx-ellipsis">{{ trackSubtitle(s) }}</span>
                  </div>
                </button>
                <button
                  v-if="s.artists?.[0]?.id"
                  type="button"
                  class="vx-track-sub-btn vx-tap"
                  :aria-label="`查看歌手 ${s.artists[0].name}`"
                  @click="openArtistSheet(s.artists[0])"
                >
                  <VxIcon name="user" :size="16" />
                </button>
                <button
                  v-if="account?.bound"
                  type="button"
                  class="vx-track-sub-btn vx-tap"
                  :class="{ 'is-liked': player.likedSet.has(String(s.id)) }"
                  :aria-label="player.likedSet.has(String(s.id)) ? '取消喜欢' : '喜欢'"
                  @click="player.toggleLike(s.id)"
                >
                  <VxIcon name="heart" :size="17" />
                </button>
                <button type="button" class="vx-track-sub-btn" :aria-label="s.title + '更多操作'" @click="actionTrack = s">•••</button>
              </div>
            </div>
          </section>

          <!-- 大家在搜 -->
          <section v-if="hotKeywords.length" class="vx-music-sec">
            <h2 class="vx-section-title">大家在搜</h2>
            <div class="vx-hot-grid">
              <button
                v-for="(item, idx) in hotKeywords.slice(0, 6)"
                :key="item.keyword"
                type="button"
                class="vx-hot-item vx-tap"
                @click="quickSearch(item.keyword)"
              >
                <span class="vx-hot-rank" :class="{ 'is-top': idx < 3 }">{{ idx + 1 }}</span>
                <span class="vx-row-title vx-ellipsis">{{ item.keyword }}</span>
              </button>
            </div>
          </section>

          <!-- 最近分享过 -->
          <section v-if="recentShares.length" class="vx-music-sec">
            <h2 class="vx-section-title">最近分享过</h2>
            <div class="vx-track-list">
              <button
                v-for="item in recentShares"
                :key="`${item.trackId}-${item.msgId}`"
                type="button"
                class="vx-track-row vx-track-main vx-tap"
                @click="playSharedTrack(item)"
              >
                <div class="vx-track-cov vx-track-ph"><VxGlassIcon name="music" :size="24" /></div>
                <div class="vx-track-copy">
                  <strong class="vx-row-title vx-ellipsis">{{ item.title || '未命名歌曲' }}</strong>
                  <span class="vx-caption vx-ellipsis">
                    {{ item.sharerName ? `${im.groupDisplayName(item.groupId, item.sharerId, item.sharerName)}分享` : '聊天分享' }}
                    <template v-if="item.artist"> · {{ item.artist }}</template>
                    <template v-if="item.duration"> · {{ item.duration }}</template>
                  </span>
                </div>
                <VxIcon name="play" :size="18" class="vx-track-play" />
              </button>
            </div>
          </section>

        </template>
      </template>
    </template>

    <VxSheet fullscreen :open="!!library" :title="library" @close="library = ''">
      <div class="library-list">
        <div v-if="library === '推荐歌单'" class="vx-pl-grid">
          <button v-for="pl in recommend" :key="pl.id" type="button" class="vx-pl-card vx-tap"
                  @click="library = ''; openPlaylistSheet(pl)">
            <div class="vx-pl-cov">
              <img v-if="pl.cover" :src="imageVariant(pl.cover)" alt="" loading="lazy" referrerpolicy="no-referrer" />
              <VxGlassIcon v-else name="music" :size="40" />
            </div>
            <div class="vx-row-title vx-ellipsis">{{ pl.name }}</div>
            <div class="vx-caption">{{ pl.trackCount != null ? pl.trackCount + ' 首' : pl.creator || '精选歌单' }}</div>
          </button>
        </div>
        <template v-else-if="library === '收藏歌单'">
          <p v-if="!saved.items.value.length">暂无收藏歌单</p>
          <button v-for="pl in saved.items.value" :key="pl.id" class="vx-btn-soft" @click="library = ''; openPlaylistSheet({id:pl.id, name:pl.title})">{{ pl.title }} ›</button>
        </template>
        <template v-else-if="library === '清空最近播放'">
          <p>将清空本机最近播放记录，播放队列和收藏不受影响。</p>
          <button class="vx-btn-solid" @click="player.clearRecent() && (library = '最近播放')">确认清空</button>
          <button class="vx-btn-soft" @click="library = '最近播放'">取消</button>
        </template>
        <template v-else>
          <button v-if="library === '最近播放' && player.recentTracks.length" class="vx-btn-soft" @click="library = '清空最近播放'">清空记录</button>
          <p v-if="!libraryTracks.length && !likeLoading">{{ library === '我喜欢' ? '暂无喜欢的歌曲' : '暂无最近播放记录' }}</p>
          <div v-for="song in libraryTracks" :key="song.id" class="vx-track-row">
            <button class="vx-track-main" @click="playSongAndOpen(song, libraryTracks); library = ''">
              <div class="vx-track-copy"><strong>{{ song.title }}</strong><br>{{ song.artist }}</div>
            </button>
            <button class="vx-track-sub-btn" :aria-label="song.title + '更多操作'" @click="actionTrack = song">•••</button>
          </div>
          <button v-if="library === '我喜欢' && (likeLoading || remaining.length)" class="vx-btn-soft" :disabled="likeLoading" @click="moreLikes">{{ likeLoading ? '加载中…' : '加载更多' }}</button>
        </template>
      </div>
    </VxSheet>
    <!-- 歌单 / 歌手曲目抽屉 -->
    <VxSheet fullscreen :open="Boolean(detailSheet)" :title="detailSheet?.title || '曲目列表'" @close="detailSheet = null">
      <button v-if="detailSheet?.kind === 'playlist'" class="vx-btn-soft" style="margin-bottom:12px" :aria-pressed="saved.has(detailSheet.id)" @click="togglePlaylist">
        {{ saved.has(detailSheet.id) ? '已收藏' : '收藏歌单' }}
      </button>
      <div v-if="detailLoading" class="vx-skel-col">
        <div v-for="i in 4" :key="i" class="vx-skel" style="height: 52px; border-radius: 16px;"></div>
      </div>
      <div v-else-if="detailError" class="vx-retry-row">
        <span class="vx-callout" style="color: var(--sub);">{{ detailError }}</span>
        <button type="button" class="vx-btn-soft sm" @click="reloadDetail">重试</button>
      </div>
      <template v-else-if="detailTracks.length">
        <button type="button" class="vx-btn-solid" style="width: 100%; margin-bottom: 14px;" @click="playDetailAll">
          播放全部（{{ detailTracks.length }} 首）
        </button>
        <div class="vx-track-list">
          <div
            v-for="s in detailTracks"
            :key="s.id"
            class="vx-track-row"
            :class="{ 'is-disabled': s.playable === false }"
          >
            <button
              type="button"
              class="vx-track-main vx-tap"
              :disabled="s.playable === false"
              @click="playSongAndOpen(s, detailTracks); detailSheet = null"
            >
              <div class="vx-track-copy">
                <div class="vx-track-title-line">
                  <strong class="vx-row-title vx-ellipsis">{{ s.title }}</strong>
                  <span v-if="s.access === 'vip'" class="vx-access-badge">VIP</span>
                  <span v-else-if="s.access === 'paid'" class="vx-access-badge">付费</span>
                </div>
                <span class="vx-caption vx-ellipsis">{{ trackSubtitle(s) }}</span>
              </div>
              <VxIcon name="play" :size="18" class="vx-track-play" />
            </button>
          </div>
        </div>
      </template>
      <p v-else class="vx-callout vx-empty-hint">暂时没有可播歌曲</p>
    </VxSheet>

    <!-- 音乐账号扫码绑定面板 -->
    <VxSheet fullscreen :open="accountSheet" :title="loginExpired ? '重新连接音乐账号' : `${account?.providerName || '音乐平台'}账号`" @close="closeAccountSheet">
      <div v-if="qrData" class="vx-qr-box">
        <img v-if="qrSrc" :src="qrSrc" alt="扫码登录二维码" class="vx-qr-img" />
        <p class="vx-callout" style="color: var(--ink);">{{ qrMsg }}</p>
        <p class="vx-caption">打开客户端扫一扫即可完成绑定</p>
        <button v-if="qrStatus === 'EXPIRED'" type="button" class="vx-btn-soft sm" @click="startQrBind">刷新二维码</button>
      </div>
      <div v-else class="vx-acct-actions">
        <p v-if="loginExpired" class="vx-callout">登录已失效。重新扫码后，你可以继续同步喜欢的歌曲和每日推荐。</p>
        <p v-else class="vx-callout" style="color: var(--sub); margin: 0 0 16px;">
          {{ account?.bound ? `当前已绑定：${account.nickname || '音乐用户'}` : '绑定后可收听个人每日推荐与歌单，凭据仅加密保存在服务端。' }}
        </p>
        <button
          v-if="!account?.bound || loginExpired"
          type="button"
          class="vx-btn-solid"
          style="width: 100%;"
          :disabled="acctBusy || !account?.bindable"
          @click="startQrBind"
        >
          {{ acctBusy ? '正在生成二维码…' : loginExpired ? '重新扫码' : '扫码绑定账号' }}
        </button>
        <template v-if="account?.bound">
          <button type="button" class="vx-btn-soft lg" style="width: 100%;" :disabled="acctBusy" @click="doRefreshAccount">刷新登录状态</button>
          <button type="button" class="vx-btn-soft lg" style="width: 100%; color: var(--err);" :disabled="acctBusy" @click="confirmUnbind = true">解除绑定</button>
        </template>
      </div>
    </VxSheet>
    <VxTrackActions :track="actionTrack" show-artist @close="actionTrack = null" @artist="library = ''; openArtistSheet($event)" />
    <VxSheet :open="confirmUnbind" title="解除音乐账号绑定？" @close="confirmUnbind = false">
      <div class="library-list">
        <p>解除后将停止同步歌单、红心与每日推荐。平台账号内的数据会保留。</p>
        <button class="vx-btn-solid" :disabled="acctBusy" @click="doUnbindAccount">确认解绑</button>
        <button class="vx-btn-soft" @click="confirmUnbind = false">取消</button>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { imageVariant } from '@/utils/imageVariant'
import { useImStore } from '@/screen/app/store/im'
import { useAuthStore } from '@/screen/app/store/auth'
import { vSwipeTabs } from '@/screen/shared/swipeTabs'
import {
  checkMusicQrcode,
  createMusicQrcode,
  fetchArtistTop,
  fetchDailySongs,
  fetchHotKeywords,
  fetchMusicAccount,
  fetchMyPlaylists,
  fetchNewSongs,
  fetchPlayerPlaylist,
  fetchPlayerTrack,
  fetchRecommendPlaylists,
  refreshMusicAccount,
  searchMusic,
  unbindMusicAccount
} from '@/screen/entities/music/api'
import { fetchRecentImMusicShares } from '../api'
import { normalizeTrack, useVeqnixPlayerStore } from '../store/veqnixPlayer'
import feedback from '@/utils/feedback'
import VxTrackActions from '../components/VxTrackActions.vue'
import { useCollection } from '../composables/useCollection'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'
import { useBackLayer } from '../composables/useBackLayer'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const im = useImStore()
const player = useVeqnixPlayerStore()
const PAGE_SIZE = 30

const loading = ref(true)
const serviceState = ref('available')
const activeTab = ref('discover')
const account = ref(null)
const dailySongs = ref([])
const newSongs = ref([])
const recommend = ref([])
const myPlaylists = ref([])
const hotKeywords = ref([])
const recentShares = ref([])

const searchOpen = ref(false)
const searchType = ref('song')
const keyword = ref('')
const searching = ref(false)
const searchError = ref('')
const searchOffset = ref(0)
const searchHasMore = ref(false)
const searchSongs = ref([])
const searchPlaylists = ref([])
const searchInputRef = ref(null)

const detailSheet = ref(null) // { kind: 'playlist'|'artist', id, title }
const detailTracks = ref([])
const detailLoading = ref(false)
const detailError = ref('')

const accountSheet = ref(false)
const acctBusy = ref(false)
const qrData = ref(null)
const qrStatus = ref('WAITING')
const qrMsg = ref('')
let qrTimer = null

const musicTabs = computed(() => {
  const list = [{ key: 'discover', label: '发现' }]
  if (auth.isLoggedIn) list.push({ key: 'mine', label: '我的' })
  if (searchSongs.value.length || searchPlaylists.value.length || searching.value || searchError.value) {
    list.push({ key: 'search', label: '搜索结果' })
  }
  return list
})

const now = new Date()
const todayLabel = `${now.getMonth() + 1} 月 ${now.getDate()} 日，星期${['日', '一', '二', '三', '四', '五', '六'][now.getDay()]}`

const loginExpired = computed(() => account.value?.bound && String(account.value.status) === '2')
const isDailyMode = computed(() => Boolean(account.value?.bound && dailySongs.value.length))
const heroPool = computed(() => isDailyMode.value ? dailySongs.value : newSongs.value)
const heroCover = computed(() => heroPool.value.find(song => song.cover)?.cover || recommend.value.find(pl => pl.cover)?.cover)

const qrSrc = computed(() => {
  const img = qrData.value?.qrImage
  if (!img) return ''
  return img.startsWith('data:') ? img : `data:image/png;base64,${img}`
})

function trackSubtitle(s) {
  const artist = s.artist || (Array.isArray(s.artists) ? s.artists.map((a) => a.name).join(' / ') : '')
  const album = s.albumName || (typeof s.album === 'object' ? s.album?.name : s.album) || ''
  return [artist, album].filter(Boolean).join(' · ') || '单曲'
}

function toggleSearch() {
  searchOpen.value = !searchOpen.value
  if (searchOpen.value) {
    nextTick(() => searchInputRef.value?.focus())
  } else {
    clearSearch()
  }
}

function clearSearch() {
  keyword.value = ''
  searchError.value = ''
  searchSongs.value = []
  searchPlaylists.value = []
  searchOffset.value = 0
  searchHasMore.value = false
  if (activeTab.value === 'search') activeTab.value = 'discover'
}

useBackLayer(searchOpen, () => {
  searchOpen.value = false
  clearSearch()
})

function quickSearch(kw) {
  searchOpen.value = true
  keyword.value = kw
  searchType.value = 'song'
  runSearch(true)
}

async function runSearch(reset = true) {
  if (!keyword.value || searching.value) return
  if (reset) {
    searchOffset.value = 0
    searchSongs.value = []
    searchPlaylists.value = []
  }
  activeTab.value = 'search'
  searching.value = true
  searchError.value = ''
  try {
    const res = await searchMusic({ keyword: keyword.value, type: searchType.value, limit: PAGE_SIZE, offset: searchOffset.value })
    if (searchType.value === 'playlist') {
      const batch = res?.playlists || []
      searchPlaylists.value = reset ? batch : [...searchPlaylists.value, ...batch]
      searchHasMore.value = batch.length >= PAGE_SIZE
    } else {
      const batch = (res?.songs || []).map(normalizeTrack).filter(Boolean)
      searchSongs.value = reset ? batch : [...searchSongs.value, ...batch]
      searchHasMore.value = batch.length >= PAGE_SIZE
    }
    searchOffset.value += PAGE_SIZE
  } catch (err) {
    searchError.value = err?.message || '搜索失败，请重试'
  } finally {
    searching.value = false
  }
}

function playSongAndOpen(song, list) {
  player.playTrack(song, list)
  router.push({ path: '/music', query: { player: '1' } })
}

function playHeroAll() {
  const first = heroPool.value.find((t) => t.playable !== false) || heroPool.value[0]
  if (first) playSongAndOpen(first, heroPool.value)
}

function playSharedTrack(item) {
  const song = normalizeTrack({ id: item.trackId, title: item.title, artist: item.artist })
  const queue = recentShares.value.map((x) => normalizeTrack({ id: x.trackId, title: x.title, artist: x.artist }))
  playSongAndOpen(song, queue)
}

const actionTrack = ref(null)
const library = ref('')
const confirmUnbind = ref(false)
const saved = useCollection('playlists')
const likes = ref([])
const remaining = ref([])
const likeLoading = ref(false)
const libraryTracks = computed(() => library.value === '我喜欢'
  ? likes.value.filter(song => player.likedSet.has(String(song.id)))
  : player.recentTracks.map(normalizeTrack))
function togglePlaylist() {
  const { id, title } = detailSheet.value
  if (saved.has(id)) saved.remove(id)
  else saved.add({ id, title })
}
async function openLikes() {
  library.value = '我喜欢'
  if (likeLoading.value) return
  likes.value = []
  remaining.value = [...player.likedSet]
  await moreLikes()
}
async function moreLikes() {
  if (likeLoading.value) return
  likeLoading.value = true
  const known = new Map([...player.recentTracks, ...player.queue, ...dailySongs.value, ...newSongs.value, ...searchSongs.value].map(t => [String(t.id), t]))
  const batch = remaining.value.splice(0, 12)
  const failed = []
  for (let i = 0; i < batch.length; i += 3) {
    const group = batch.slice(i, i + 3)
    const results = await Promise.allSettled(group.map(async id => known.get(id) || await fetchPlayerTrack(id)))
    results.forEach((r, j) => {
      if (r.status === 'fulfilled' && r.value?.id) likes.value.push(normalizeTrack(r.value))
      else failed.push(group[j])
    })
  }
  if (failed.length) {
    remaining.value.push(...failed)
    feedback.warning('部分歌曲加载失败，可重试')
  }
  likeLoading.value = false
}

async function openPlaylistSheet(pl) {
  detailSheet.value = { kind: 'playlist', id: pl.id, title: pl.name || '歌单' }
  await loadDetail()
}

async function openArtistSheet(artist) {
  if (!artist?.id) return
  detailSheet.value = { kind: 'artist', id: artist.id, title: `${artist.name} · 热门歌曲` }
  await loadDetail()
}

async function loadDetail() {
  const target = detailSheet.value
  if (!target) return
  detailLoading.value = true
  detailError.value = ''
  detailTracks.value = []
  try {
    const res = target.kind === 'artist'
      ? await fetchArtistTop(target.id)
      : await fetchPlayerPlaylist(target.id)
    if (target !== detailSheet.value) return
    const raw = Array.isArray(res) ? res : (res?.tracks || res?.songs || [])
    detailTracks.value = raw.map(normalizeTrack).filter(Boolean)
  } catch (err) {
    if (target === detailSheet.value) detailError.value = err?.message || '曲目加载失败'
  } finally {
    if (target === detailSheet.value) detailLoading.value = false
  }
}

function reloadDetail() {
  loadDetail()
}

function playDetailAll() {
  const first = detailTracks.value.find((t) => t.playable !== false) || detailTracks.value[0]
  if (!first) return
  playSongAndOpen(first, detailTracks.value)
  detailSheet.value = null
}

function stopQrPoll() {
  if (qrTimer) {
    clearInterval(qrTimer)
    qrTimer = null
  }
}

function closeAccountSheet() {
  stopQrPoll()
  qrData.value = null
  accountSheet.value = false
}

async function startQrBind() {
  acctBusy.value = true
  stopQrPoll()
  try {
    const res = await createMusicQrcode()
    qrData.value = res
    qrStatus.value = 'WAITING'
    qrMsg.value = '请使用音乐客户端扫码'
    qrTimer = window.setInterval(async () => {
      if (!qrData.value?.key) return
      try {
        const chk = await checkMusicQrcode(qrData.value.key)
        qrStatus.value = chk?.status || 'WAITING'
        qrMsg.value = chk?.message || (qrStatus.value === 'CONFIRMING' ? '已扫码，请在手机确认' : '等待扫码')
        if (qrStatus.value === 'BOUND') {
          stopQrPoll()
          feedback.success('账号已绑定')
          closeAccountSheet()
          await loadPage()
        } else if (qrStatus.value === 'EXPIRED') {
          stopQrPoll()
        }
      } catch { /* retry next tick */ }
    }, 2200)
  } catch (err) {
    feedback.error(err?.message || '生成二维码失败')
  } finally {
    acctBusy.value = false
  }
}

async function doRefreshAccount() {
  acctBusy.value = true
  try {
    account.value = await refreshMusicAccount()
    feedback.success('登录状态已刷新')
  } catch (err) {
    feedback.error(err?.message || '刷新失败')
  } finally {
    acctBusy.value = false
  }
}

async function doUnbindAccount() {
  acctBusy.value = true
  try {
    await unbindMusicAccount()
    confirmUnbind.value = false
    player.likedSet = new Set()
    feedback.success('已解除绑定')
    closeAccountSheet()
    await loadPage()
  } catch (err) {
    feedback.error(err?.message || '解绑失败')
  } finally {
    acctBusy.value = false
  }
}

async function loadPage() {
  loading.value = true
  serviceState.value = 'available'
  player.ensurePlayer()
  try {
    if (auth.isLoggedIn) {
      const acct = await fetchMusicAccount()
      account.value = acct
      if (acct?.serviceEnabled === false) {
        serviceState.value = 'disabled'
        return
      }
      const [recRes, newRes, hotRes, dailyRes, minePlRes, shareRes] = await Promise.allSettled([
        fetchRecommendPlaylists(12),
        fetchNewSongs(),
        fetchHotKeywords(),
        acct?.bound ? fetchDailySongs() : Promise.resolve([]),
        acct?.bound ? fetchMyPlaylists() : Promise.resolve([]),
        fetchRecentImMusicShares(10),
        player.loadLikes()
      ])
      recommend.value = recRes.status === 'fulfilled' && Array.isArray(recRes.value) ? recRes.value : []
      newSongs.value = newRes.status === 'fulfilled' && Array.isArray(newRes.value) ? newRes.value.map(normalizeTrack).filter(Boolean) : []
      hotKeywords.value = hotRes.status === 'fulfilled' && Array.isArray(hotRes.value) ? hotRes.value : []
      dailySongs.value = dailyRes.status === 'fulfilled' && Array.isArray(dailyRes.value) ? dailyRes.value.map(normalizeTrack).filter(Boolean) : []
      myPlaylists.value = minePlRes.status === 'fulfilled' && Array.isArray(minePlRes.value) ? minePlRes.value : []
      recentShares.value = shareRes.status === 'fulfilled' && Array.isArray(shareRes.value) ? shareRes.value : []
    } else {
      const [recRes, newRes, hotRes] = await Promise.allSettled([
        fetchRecommendPlaylists(12),
        fetchNewSongs(),
        fetchHotKeywords()
      ])
      recommend.value = recRes.status === 'fulfilled' && Array.isArray(recRes.value) ? recRes.value : []
      newSongs.value = newRes.status === 'fulfilled' && Array.isArray(newRes.value) ? newRes.value.map(normalizeTrack).filter(Boolean) : []
      hotKeywords.value = hotRes.status === 'fulfilled' && Array.isArray(hotRes.value) ? hotRes.value : []
    }
  } catch {
    serviceState.value = 'error'
  } finally {
    loading.value = false
  }
}

onMounted(loadPage)
onBeforeUnmount(stopQrPoll)
</script>

<style scoped>
.vx-music-page.has-mini {
  padding-bottom: calc(var(--vx-safe-bottom) + 96px);
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-music-search {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 46px;
  padding: 0 10px 0 14px;
  border-radius: 23px;
  background: var(--fill);
  margin-bottom: 14px;
}

.vx-ms-ic { color: var(--sub); flex: none; }
.vx-ms-input { flex: 1; min-width: 0; font-size: 16px; color: var(--ink); }
.vx-ms-type {
  min-height: 36px;
  padding: 0 8px;
  border: 0;
  border-radius: 12px;
  background: var(--card);
  color: var(--ink);
  font-size: 14px;
  font-weight: 600;
}
.vx-ms-clear {
  width: 44px;
  height: 44px;
  margin-right: -6px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-now-card {
  position: relative;
  overflow: hidden;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  margin-bottom: 14px;
}

.vx-now-glow {
  position: absolute;
  inset: 0;
  background: radial-gradient(circle at 20% 50%, color-mix(in srgb, var(--seed) 16%, transparent), transparent 65%);
  pointer-events: none;
  opacity: .5;
}

.vx-now-glow.is-running {
  animation: vx-music-glow 4.2s ease-in-out infinite;
}

.vx-now-cov {
  width: 46px;
  height: 46px;
  border-radius: 14px;
  object-fit: cover;
  flex: none;
  position: relative;
  z-index: 1;
}

.vx-now-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  text-align: left;
  position: relative;
  z-index: 1;
}

.vx-now-play {
  width: 44px;
  height: 44px;
  border-radius: 22px;
  background: var(--solid);
  color: var(--solidT);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  position: relative;
  z-index: 1;
}

.music-now__levels {
  display: inline-flex;
  align-items: flex-end;
  gap: 3px;
  height: 16px;
  position: relative;
  z-index: 1;
}

.music-now__levels i {
  display: block;
  width: 3px;
  height: 100%;
  border-radius: 2px;
  background: var(--seed);
  transform-origin: bottom;
}

.music-now__levels.is-visible {
  animation: vx-music-wave 1.1s ease-in-out infinite;
}

@keyframes vx-music-glow {
  0%, 100% { opacity: .35; }
  50% { opacity: .8; }
}

@keyframes vx-music-wave {
  0%, 100% { transform: scaleY(.45); }
  50% { transform: scaleY(1); }
}

@media (prefers-reduced-motion: reduce) {
  .vx-now-glow.is-running,
  .music-now__levels.is-visible {
    animation: none;
  }
}

.music-page__tabs {
  margin-bottom: 14px;
}

.vx-skel-col {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-daily-hero {
  position:relative;isolation:isolate;overflow:hidden;display:flex;align-items:end;justify-content:space-between;
  min-height:clamp(168px,48vw,228px);margin-bottom:22px;padding:20px;color:white;background:var(--lg-action);
}
.daily-photo,.vx-daily-hero::after {position:absolute;inset:0;width:100%;height:100%;object-fit:cover;z-index:-2}
.vx-daily-hero::after {content:"";background:linear-gradient(#1223491c 25%,#070f2ecd);z-index:-1}
.vx-daily-date,.vx-daily-play {background:#12204950;backdrop-filter:blur(14px);box-shadow:inset 0 0 0 1px #fff9;border-radius:25px}
.vx-daily-date {position:absolute;left:18px;top:16px;font-size:13px;padding:6px 12px}
.vx-daily-left {display:grid;gap:6px;font-size:14px}
.vx-daily-left strong {font-size:23px}
.vx-daily-play {width:46px;height:46px;display:grid;place-items:center;color:white}
.vx-daily-play:disabled {opacity:.45}

.vx-stack-ph {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--own);
}

.vx-music-sec {
  margin-bottom: 22px;
}

.vx-pl-strip {
  display: flex;
  gap: 12px;
  overflow-x: auto;
  scrollbar-width: none;
  padding-bottom: 4px;
}
.vx-pl-strip::-webkit-scrollbar { display: none; }

.vx-pl-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.vx-pl-card {
  width: 132px;
  flex: none;
  display: flex;
  flex-direction: column;
  gap: 6px;
  text-align: left;
}

.vx-pl-grid .vx-pl-card {
  width: 100%;
}

.vx-pl-cov {
  width: 100%;
  aspect-ratio: 1;
  border-radius: 20px;
  overflow: hidden;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
}

.vx-pl-cov img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-hot-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px 12px;
}

.vx-hot-item {
  min-height: 44px;
  display: flex;
  align-items: center;
  gap: 8px;
  text-align: left;
}

.vx-hot-rank {
  width: 20px;
  font-size: 14px;
  font-weight: 700;
  color: var(--sub);
  text-align: center;
  font-variant-numeric: tabular-nums;
}

.vx-hot-rank.is-top { color: var(--on); }

.vx-track-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.library-tabs { display:flex; flex-wrap:wrap; gap:8px; padding-block:12px }
.library-tabs button { flex:1; padding-inline:6px; white-space:nowrap }
.library-list { display:grid; gap:10px; overflow-wrap:anywhere }
.vx-track-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 58px;
  border-radius: 18px;
  padding: 4px 6px;
}

.vx-track-row.is-playing {
  background: var(--own);
}

.vx-track-row.is-disabled {
  opacity: .5;
}

.vx-track-main {
  flex: 1;
  min-width: 0;
  min-height: 50px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-track-cov {
  width: 46px;
  height: 46px;
  border-radius: 14px;
  object-fit: cover;
  flex: none;
}

.vx-track-ph {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--own);
}

.vx-track-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-track-title-line {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.vx-access-badge {
  flex: none;
  padding: 1px 6px;
  border-radius: 6px;
  background: var(--btn);
  color: var(--on);
  font-size: 10px;
  font-weight: 700;
}

.vx-track-play {
  color: var(--on);
  flex: none;
}

.vx-track-sub-btn {
  width: 44px;
  height: 44px;
  border-radius: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
  flex: none;
}

.vx-track-sub-btn.is-liked {
  color: var(--err);
}

.vx-load-more-btn {
  width: 100%;
  margin-top: 12px;
}

.vx-acct-card {
  width: 100%;
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-bind-guide {
  padding: 18px;
}

.vx-retry-row {
  padding: 14px 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.vx-sub-ic { color: var(--sub); flex: none; }
.vx-empty-hint { text-align: center; padding: 24px 0; color: var(--sub); }

.vx-qr-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  text-align: center;
}

.vx-qr-img {
  width: 180px;
  height: 180px;
  border-radius: 16px;
  background: #fff;
  padding: 8px;
}

.vx-acct-actions {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.recommend-heading { display:flex; align-items:center; justify-content:space-between }
.recommend-heading button { min-height:44px; color:var(--on) }
</style>

<style>
html[data-ambient-paused] .vx-music-page .vx-now-glow.is-running,
html[data-ambient-inactive] .vx-music-page .vx-now-glow.is-running,
html[data-ambient-paused] .vx-music-page .music-now__levels.is-visible,
html[data-ambient-inactive] .vx-music-page .music-now__levels.is-visible {
  animation-play-state: paused;
}
</style>
