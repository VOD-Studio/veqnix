<template>
  <div class="kb-chunk-form">
    <el-form-item label="分片策略">
      <el-select :model-value="modelValue.strategy" style="width: 100%" @change="onStrategyChange">
        <el-option v-for="s in catalog.strategies" :key="s.code" :label="s.label" :value="s.code" />
      </el-select>
      <div v-if="current" class="kb-chunk-form__tip">{{ current.description }}</div>
    </el-form-item>

    <el-form-item label="分片长度">
      <el-input-number v-model="modelValue.chunkSize" :min="catalog.minSize" :max="catalog.maxSize" :step="50" />
      <span class="kb-chunk-form__unit">字</span>
      <div class="kb-chunk-form__tip">
        每个分片（含标题前缀与重叠）的字数上限，{{ catalog.minSize }} ~ {{ catalog.maxSize }}。
        AI 助手每个片段最多展示 {{ catalog.maxSize }} 字，所以不允许更大。越小越精准、分片越多；越大上下文越完整
      </div>
    </el-form-item>

    <el-form-item v-if="current?.usesOverlap" label="块间重叠">
      <el-input-number v-model="modelValue.overlap" :min="0" :max="maxOverlap" :step="10" />
      <span class="kb-chunk-form__unit">字</span>
      <div class="kb-chunk-form__tip">后一块开头带上前一块末尾的若干字，避免语义被切断；上限为分片长度的 1/4</div>
    </el-form-item>

    <el-form-item v-if="current?.usesHeadingLevel" label="切到标题级">
      <el-select v-model="modelValue.headingLevel" style="width: 160px">
        <el-option v-for="n in 6" :key="n" :label="`${n} 级标题`" :value="n" />
      </el-select>
      <div class="kb-chunk-form__tip">遇到不超过这一级的标题就另起一块，更深的小标题并入上一块</div>
    </el-form-item>

    <el-form-item v-if="current?.usesSeparator" label="分隔符">
      <el-input v-model="modelValue.separator" maxlength="50" placeholder="如 --- 或 ###">
        <template #append>
          <el-dropdown trigger="click" @command="(v) => (modelValue.separator = v)">
            <el-button>常用</el-button>
            <template #dropdown>
              <el-dropdown-menu class="admin-sliding-dropdown" v-sliding-highlight="adminDropdownHighlight">
                <el-dropdown-item v-for="p in SEPARATOR_PRESETS" :key="p.value" :command="p.value">{{ p.label }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </template>
      </el-input>
      <div class="kb-chunk-form__tip">按它把文档切开，每段一块。可输入 \n 表示换行、\t 表示制表</div>
    </el-form-item>

    <el-form-item v-if="current?.usesPrefix !== false" label="标题前缀">
      <el-switch v-model="modelValue.prefix" />
      <div class="kb-chunk-form__tip">在每个分片前加【文档标题 &gt; 章节】，让标题里的词也能被检索到（会占用一点分片长度）</div>
    </el-form-item>
    <el-form-item v-else label="标题前缀">
      <el-tag type="success" size="small">恒开</el-tag>
      <div class="kb-chunk-form__tip">该策略的工作表名必须进分片前缀，行数据才有归属，不可关闭</div>
    </el-form-item>
  </div>
</template>

<script setup>
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { adminDropdownHighlight } from '@/layout/components/adminMenuHighlight'

/**
 * 分片策略与参数表单（上传与重新分片共用）。
 * modelValue 为 { strategy, chunkSize, overlap, prefix, headingLevel, separator }，直接就地修改（由父组件持有）。
 * 策略目录 catalog 来自后端 /chunk-strategies，哪个策略用哪些参数由后端声明，这里不写死。
 */
const props = defineProps({
  modelValue: { type: Object, required: true },
  catalog: { type: Object, required: true }
})

const SEPARATOR_PRESETS = [
  { label: '--- （横线）', value: '---' },
  { label: '### （三井号）', value: '###' },
  { label: '=== （等号线）', value: '===' },
  { label: '三个连续换行', value: '\\n\\n\\n' },
  { label: '两个连续换行（空行）', value: '\\n\\n' }
]

const current = computed(() => props.catalog.strategies.find((s) => s.code === props.modelValue.strategy))
const maxOverlap = computed(() => Math.min(props.catalog.maxOverlap, Math.floor((props.modelValue.chunkSize || 0) / 4)))

// 分片长度调小后，重叠不能超过新长度的 1/4
watch(() => props.modelValue.chunkSize, () => {
  if (props.modelValue.overlap > maxOverlap.value) props.modelValue.overlap = maxOverlap.value
})

/** 换策略：把全部参数重置成该策略的默认值（避免带着上一个策略的参数） */
function onStrategyChange(code) {
  const target = props.catalog.strategies.find((s) => s.code === code)
  Object.assign(props.modelValue, { strategy: code, ...target.defaults })
}
</script>

<script>
/** 取某策略的默认配置（给外部初始化表单用） */
export function defaultChunkConfig(catalog, code = 'PARAGRAPH') {
  const target = catalog.strategies.find((s) => s.code === code) || catalog.strategies[0]
  return { strategy: target.code, ...target.defaults }
}
</script>

<style lang="scss" scoped>
.kb-chunk-form {
  &__tip {
    width: 100%;
    margin-top: 2px;
    font-size: 12px;
    line-height: 1.5;
    color: var(--el-text-color-secondary);
  }

  &__unit {
    margin-left: 6px;
    color: var(--el-text-color-secondary);
  }
}
</style>
