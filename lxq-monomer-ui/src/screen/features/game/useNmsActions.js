import { ref, computed } from 'vue'
import feedback from '@/utils/feedback'

// Web 和 APP 共用目标选择、应答、交易与技能的服务端协议。
export function useNmsActions(room, prompt, mySeatNo, seatName, dispatch) {
  // ---- 出牌阶段选择态 ----
  const selectedCard = ref(null)
  // ---- 技能目标选择（替代 window.prompt；KONG_JIANG 需先选 2 张弃牌） ----
  const armedSkill = ref(null)
  const skillCards = ref([])
  // ---- 借刀杀人：第一阶段已选持械者，等待点击被攻击者 ----
  const borrowVictim = ref(null)
  // ---- 询问选择态 ----
  const promptSelected = ref([])
  // ---- 交易弹窗 ----
  const tradeVisible = ref(false)
  const tradeSeat = ref(null)
  const tradeMoney = ref(0)
  const tradeCards = ref([])
  // ---- 甩锅/抢功槽位偏好（随机手牌 / 判定区） ----
  const dismantleJudge = ref(false)

  /** 可主动发动的技能（简单策略：有编码即给按钮，服务端校验次数/条件） */
  const activeSkills = computed(() => {
    const codes = ['GU_QUAN', 'KONG_JIANG', 'JIA_XIN', 'LI_ZHI_WEI_XIE']
    return (room.value?.mySkills || []).filter((skill) => codes.includes(skill.code))
  })

  /** 出牌阶段：是否可以点选牌 */
  const canSelectHand = computed(() => {
    if (!room.value?.myTurn) return false
    const kind = prompt.value?.kind
    return kind === 'PLAY' || kind === 'DISCARD' || kind === 'ALIGN_PICK'
      || kind === 'DODGE' || kind === 'RESCUE' || kind === 'SHIELD'
      || kind === 'RETALIATE' || kind === 'PIERCE' || kind === 'COUNTER' || kind === 'OKR_CHAIN' || kind === 'DUEL' || kind === 'BORROW_BLADE'
  })
  const promptSelectedCards = computed(() => (room.value?.myHand || [])
    .filter((card) => promptSelected.value.includes(card.uid) || skillCards.value.includes(card.uid)))

  /** 是/否 询问：需要选牌的类型在确认前先点牌 */
  const yesNoPrompt = computed(() => prompt.value && ['DODGE', 'RESCUE', 'SHIELD', 'RETALIATE',
    'PIERCE', 'COUNTER', 'OKR_CHAIN', 'DUEL', 'BORROW_BLADE'].includes(prompt.value.kind))
  const canConfirmYes = computed(() => {
    const needCard = ['DODGE', 'RESCUE', 'SHIELD', 'RETALIATE', 'PIERCE', 'COUNTER', 'OKR_CHAIN', 'DUEL', 'BORROW_BLADE']
    if (!needCard.includes(prompt.value?.kind)) return true
    if (prompt.value.kind === 'RESCUE' && !prompt.value.playableCards?.length) return promptSelected.value.length === 2
    if (prompt.value.kind === 'RESCUE' && prompt.value.playableCards?.length) {
      return promptSelected.value.some((uid) => prompt.value.playableCards.includes(uid))
    }
    if (prompt.value.playableCards?.length) {
      return promptSelected.value.some((uid) => prompt.value.playableCards.includes(uid))
    }
    return false
  })

  /** 当前可选目标（三态：技能待选目标 → 借刀第二阶段选受害者 → 选牌后的合法目标） */
  const targetableSeats = computed(() => {
    if (!room.value?.myTurn || prompt.value?.kind !== 'PLAY') return new Set()
    const seats = room.value?.seats || []
    if (armedSkill.value) {
      return new Set(seats.filter((seat) => seat.alive && seat.seatNo !== mySeatNo.value)
        .map((seat) => seat.seatNo))
    }
    if (borrowVictim.value) {
      return new Set(seats.filter((seat) => seat.alive && seat.seatNo !== mySeatNo.value
        && seat.seatNo !== borrowVictim.value.toolSeat).map((seat) => seat.seatNo))
    }
    if (!selectedCard.value) return new Set()
    return new Set(playTargetsFor(selectedCard.value.uid))
  })

  /** 只能在被指定时打出的响应牌（出牌阶段给出提示而不是白跑一趟服务端） */
  const RESPONSE_ONLY = ['WU_SUO', 'YI_DU_BU_HUI']
  const tradeCandidates = computed(() => (room.value?.seats || [])
    .filter((seat) => seat.alive && seat.seatNo !== mySeatNo.value).map((seat) => seat.seatNo))

  function playTargetsFor(uid) {
    return room.value?.playTargets?.[uid] || prompt.value?.targetsByCard?.[uid] || []
  }

  // ---- 出牌阶段 ----

  function toggleHand(card) {
    const kind = prompt.value?.kind
    if (kind === 'PLAY') {
      // 空降高管：先点选 2 张要弃的牌
      if (armedSkill.value?.skill.code === 'KONG_JIANG') {
        const index = skillCards.value.indexOf(card.uid)
        if (index >= 0) skillCards.value.splice(index, 1)
        else if (skillCards.value.length < 2) skillCards.value.push(card.uid)
        else feedback.warning('最多选 2 张')
        return
      }
      if (armedSkill.value || borrowVictim.value) return // 目标选择中不参与选牌
      selectedCard.value = selectedCard.value?.uid === card.uid ? null : card
      return
    }
    if (kind === 'DISCARD') {
      toggleIn(promptSelected, card.uid)
      return
    }
    if (kind === 'ALIGN_PICK') {
      dispatch({ choice: 'yes', cardUids: [card.uid] }, true)
      return
    }
    // 响应类询问：点牌即选中（是/否按钮确认）
    if (yesNoPrompt.value) toggleIn(promptSelected, card.uid)
  }

  function toggleIn(list, uid) {
    const index = list.value.indexOf(uid)
    if (index >= 0) list.value.splice(index, 1)
    else list.value.push(uid)
  }

  function clickTarget(seat) {
    if (!room.value?.myTurn || !seat.alive) return
    const kind = prompt.value?.kind
    // 技能目标（点选式中枢：替代原 window.prompt 输入座位号）
    if (kind === 'PLAY' && armedSkill.value) {
      if (!targetableSeats.value.has(seat.seatNo)) return
      if (armedSkill.value.skill.code === 'KONG_JIANG' && skillCards.value.length !== 2) {
        feedback.warning('请先在下方点选 2 张要弃置的牌')
        return
      }
      dispatch({
        action: 'use_skill',
        skillCode: armedSkill.value.skill.code,
        targetSeat: seat.seatNo,
        cardUids: armedSkill.value.skill.code === 'KONG_JIANG' ? skillCards.value.slice() : undefined
      })
      cancelArmedSkill()
      return
    }
    // 借刀杀人第二步：选被攻击的对象
    if (kind === 'PLAY' && borrowVictim.value) {
      if (!targetableSeats.value.has(seat.seatNo)) return
      dispatch({
        action: 'play_card',
        cardUids: [borrowVictim.value.card.uid],
        targetSeat: borrowVictim.value.toolSeat,
        targetSeatB: seat.seatNo
      })
      cancelSelect()
      return
    }
    if (kind === 'PLAY' && selectedCard.value) {
      if (!targetableSeats.value.has(seat.seatNo)) return
      if (selectedCard.value.code === 'JIE_DAO_SHA_REN') {
        // 借刀杀人需要两个目标：先点持械者，再点被攻击者
        borrowVictim.value = { card: selectedCard.value, toolSeat: seat.seatNo }
        feedback.info(`目标已选：${seatName(seat.seatNo)}，请点击被攻击的对象`)
        return
      }
      dispatch({
        action: 'play_card',
        cardUids: [selectedCard.value.uid],
        targetSeat: seat.seatNo,
        slot: dismantleJudgePrefer() ? 'JUDGE' : undefined
      })
      cancelSelect()
      return
    }
    if (kind === 'VOTE') {
      if (seat.seatNo === mySeatNo.value || !prompt.value.candidates.includes(seat.seatNo)) return
      replyVote(seat.seatNo)
      return
    }
    if (kind === 'BOSS_FINE') {
      dispatch({ choice: 'yes', payloadSeat: seat.seatNo }, true)
    }
  }

  function dismantleJudgePrefer() {
    // 甩锅选中时若勾选了"拆判定区"则带上槽位
    return selectedCard.value?.code === 'SHUAI_GUO' && dismantleJudge.value
  }

  function playSelected() {
    if (!selectedCard.value) return
    if (RESPONSE_ONLY.includes(selectedCard.value.code)) {
      feedback.warning(`【${selectedCard.value.name}】只能在被指定时打出（别人攻击/锦囊指向你时）`)
      return
    }
    const targets = playTargetsFor(selectedCard.value.uid)
    if (targets.length) return // 必须点目标
    dispatch({ action: 'play_card', cardUids: [selectedCard.value.uid] })
    cancelSelect()
  }

  function cancelSelect() {
    selectedCard.value = null
    dismantleJudge.value = false
    borrowVictim.value = null
  }

  /** 取消技能待选状态（取消按钮与发动成功后调用） */
  function cancelArmedSkill() {
    armedSkill.value = null
    skillCards.value = []
  }

  function endPlay() {
    dispatch({ action: 'end' })
  }

  function buyDraw() {
    dispatch({ action: 'buy_draw' })
  }

  function sellEquip() {
    const mine = room.value?.seats?.find((seat) => seat.seatNo === mySeatNo.value)
    const slot = mine?.horseAtk ? 'HORSE_ATK' : mine?.horseDef ? 'HORSE_DEF'
      : mine?.weapon ? 'WEAPON' : mine?.armor ? 'ARMOR' : null
    if (!slot) {
      feedback.warning('没有可变卖的装备')
      return
    }
    dispatch({ action: 'sell_equip', slot })
  }

  function useSkill(skill) {
    // 需要目标的技能走"点选玩家"模式（原先用 window.prompt 输座位号，玩家根本不知道谁几号）
    if (skill.code === 'KONG_JIANG') {
      if ((room.value.myHand || []).length < 2) {
        feedback.warning('空降高管需弃 2 张手牌')
        return
      }
      armedSkill.value = { skill }
      skillCards.value = []
      feedback.info('先点选 2 张要弃置的牌，再点击目标玩家')
      return
    }
    if (skill.code === 'GU_QUAN') {
      if (room.value.companyMoney < 1000) {
        feedback.warning('公账余额不足 1000 元')
        return
      }
      armedSkill.value = { skill }
      feedback.info('点击要发牌的目标玩家（公账支付 1000 元，其摸 2 张）')
      return
    }
    // 加薪谈判 / 离职威胁无需选目标（拼点对象由引擎处理）
    dispatch({ action: 'use_skill', skillCode: skill.code })
  }

  function openTrade() {
    tradeSeat.value = tradeCandidates.value[0] ?? null
    tradeMoney.value = 0
    tradeCards.value = []
    tradeVisible.value = true
  }

  function toggleTradeCard(card) {
    toggleIn(tradeCards, card.uid)
  }

  function sendTrade() {
    tradeVisible.value = false
    dispatch({
      action: 'trade',
      targetSeat: tradeSeat.value,
      money: tradeMoney.value || 0,
      cardUids: tradeCards.value
    })
  }

  // ---- 询问应答 ----

  function replyYes() {
    const kind = prompt.value?.kind
    const payload = { choice: 'yes', cardUids: promptSelected.value.slice() }
    if (kind === 'OKR_CHAIN') {
      payload.payloadSeat = prompt.value.suggestTarget
    }
    if (kind === 'RESCUE') {
      // 未点请假牌且可用技能（团队协作）→ 走技能标记
      const pickedQingJia = promptSelected.value.some((uid) => prompt.value.playableCards?.includes(uid))
      if (!pickedQingJia && prompt.value.playableCards?.length) {
        feedback.info('请先点选一张【请假】牌')
        return
      }
      if (!prompt.value.playableCards?.length && promptSelected.value.length === 2) {
        payload.skillCode = 'TUAN_DUI'
      }
    }
    dispatch(payload, true)
    promptSelected.value = []
  }

  function replyNo() {
    dispatch({ choice: 'no' }, true)
    promptSelected.value = []
  }

  function replyDiscard() {
    dispatch({ choice: 'yes', cardUids: promptSelected.value.slice() }, true)
    promptSelected.value = []
  }

  function replyVote(seatNo) {
    dispatch({ choice: 'yes', payloadSeat: seatNo }, true)
  }

  function pickSkill(code) {
    dispatch({ choice: 'yes', skillCode: code }, true)
  }

  function replyBossTie(seatNo) {
    dispatch({ choice: 'yes', payloadSeat: seatNo }, true)
  }

  return {
    selectedCard, armedSkill, skillCards, borrowVictim, promptSelected,
    tradeVisible, tradeSeat, tradeMoney, tradeCards, dismantleJudge,
    activeSkills, canSelectHand, promptSelectedCards, yesNoPrompt, canConfirmYes,
    targetableSeats, RESPONSE_ONLY, tradeCandidates, playTargetsFor, toggleHand,
    toggleIn, clickTarget, dismantleJudgePrefer, playSelected, cancelSelect,
    cancelArmedSkill, endPlay, buyDraw, sellEquip, useSkill,
    openTrade, toggleTradeCard, sendTrade, replyYes, replyNo,
    replyDiscard, replyVote, pickSkill, replyBossTie
  }
}
