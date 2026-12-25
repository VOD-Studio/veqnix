<template>
  <button
    type="button"
    role="switch"
    class="vx-switch"
    :class="{ 'is-on': modelValue, 'is-disabled': disabled }"
    :aria-checked="String(Boolean(modelValue))"
    :aria-label="label"
    :disabled="disabled"
    @click="toggle"
  >
    <span class="vx-switch__track mv" aria-hidden="true"></span>
  </button>
</template>

<script setup>
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  disabled: { type: Boolean, default: false },
  label: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue', 'change'])

function toggle() {
  if (props.disabled) return
  const next = !props.modelValue
  emit('update:modelValue', next)
  emit('change', next)
}
</script>

<style scoped>
.vx-switch {
  position: relative;
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 50px;
  min-height: 44px;
  padding: 7px 0;
  background: transparent;
}

.vx-switch__track {
  position: relative;
  display: block;
  width: 50px;
  height: 30px;
  border-radius: 15px;
  background: var(--sw);
  transition: background .3s var(--vx-ease-switch);
}

.vx-switch.is-on .vx-switch__track {
  background: var(--seed);
}

.vx-switch.is-disabled {
  opacity: .45;
  pointer-events: none;
}

.vx-switch__track::before {
  content: '';
  position: absolute;
  left: 3px;
  top: 3px;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: #FFFFFF;
  box-shadow: 0 2px 5px rgba(0, 0, 0, .22);
  transition: transform .3s var(--vx-ease-switch);
}

.vx-switch.is-on .vx-switch__track::before {
  transform: translateX(20px);
}
</style>
