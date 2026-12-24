<template>
  <div class="tech-hero-overlay" aria-hidden="true">
    <div class="tech-hero-overlay__hud tech-hero-overlay__hud--left"></div>
    <div class="tech-hero-overlay__hud tech-hero-overlay__hud--right"></div>
    <div class="tech-hero-overlay__holo-stage fx-bob">
      <i class="tech-hero-overlay__ring tech-hero-overlay__ring--outer fx-rotate-dash"></i>
      <i class="tech-hero-overlay__ring tech-hero-overlay__ring--inner"></i>
      <i class="tech-hero-overlay__platform fx-flicker"></i>
      <span>全息映射 · 稳定运行</span>
    </div>
  </div>
</template>

<style>
.screen-scope .tech-hero-overlay {
  position: relative;
  z-index: 3;
  width: min(100%, var(--screen-max-width));
  margin: 14px auto 0;
  pointer-events: none;
}

.screen-scope .tech-hero-overlay__hud {
  position: absolute;
  top: 5px;
  width: 78px;
  height: 22px;
  border-top: 1px solid rgba(0, 228, 255, 0.46);
}

.screen-scope .tech-hero-overlay__hud::after {
  position: absolute;
  top: 5px;
  width: 42px;
  height: 1px;
  content: '';
  background: rgba(0, 228, 255, 0.28);
  box-shadow: 0 7px 0 rgba(0, 228, 255, 0.14);
}

.screen-scope .tech-hero-overlay__hud--left {
  left: 0;
  border-left: 1px solid rgba(0, 228, 255, 0.46);
}

.screen-scope .tech-hero-overlay__hud--left::after { left: 8px; }

.screen-scope .tech-hero-overlay__hud--right {
  right: 0;
  border-right: 1px solid rgba(0, 228, 255, 0.46);
}

.screen-scope .tech-hero-overlay__hud--right::after { right: 8px; }

.screen-scope .tech-hero-overlay__holo-stage {
  position: absolute;
  top: clamp(92px, 14vh, 138px);
  left: calc(50% - 350px);
  width: 330px;
  height: 330px;
  filter: drop-shadow(0 0 12px rgba(0, 228, 255, 0.22));
}

.screen-scope .tech-hero-overlay__ring {
  position: absolute;
  inset: 0;
  border: 1px dashed rgba(0, 228, 255, 0.42);
  border-radius: 50%;
}

.screen-scope .tech-hero-overlay__ring--inner {
  inset: 36px;
  border-style: dotted;
  border-color: rgba(0, 122, 255, 0.55);
}

.screen-scope .tech-hero-overlay__platform {
  position: absolute;
  right: 34px;
  bottom: 20px;
  left: 34px;
  height: 34px;
  border: 1px solid rgba(0, 228, 255, 0.52);
  border-radius: 50%;
  background: radial-gradient(ellipse, rgba(0, 228, 255, 0.34), rgba(0, 122, 255, 0.08) 48%, transparent 72%);
  box-shadow: 0 0 32px rgba(0, 228, 255, 0.32), inset 0 0 18px rgba(0, 228, 255, 0.18);
}

.screen-scope .tech-hero-overlay__holo-stage span {
  position: absolute;
  bottom: -8px;
  left: 50%;
  color: rgba(157, 219, 239, 0.7);
  font-family: var(--screen-font-numeric);
  font-size: 8px;
  letter-spacing: 0.12em;
  white-space: nowrap;
  transform: translateX(-50%);
}

@media (max-width: 991.98px) {
  .screen-scope .tech-hero-overlay { padding: 0 12px; }
  .screen-scope .tech-hero-overlay__hud { display: none; }
  .screen-scope .tech-hero-overlay__holo-stage {
    --fx-bob-x: -50%;
    top: 100px;
    left: 50%;
    width: min(74vw, 310px);
    height: min(74vw, 310px);
    transform: translateX(-50%);
  }
}

</style>
