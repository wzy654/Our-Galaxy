<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { coordinateText, parseCoordinates } from '@/utils/coordinates'
import MemoryImage from '@/components/MemoryImage.vue'
import { uploadImage } from '@/api/files'
import { createMemory, updateMemory } from '@/api/memories'
import type { FileInfo, Memory, MemoryInput } from '@/types/api'

const props = defineProps<{
  modelValue: boolean
  memory: Memory | null
}>()

const emit = defineEmits<{
  'update:modelValue': [visible: boolean]
  saved: [memory: Memory]
}>()

const submitting = ref(false)
const uploading = ref(false)
const selectedFiles = ref<FileInfo[]>([])
const fileInput = ref<HTMLInputElement | null>(null)
const tagsText = ref('')
const coordinates = ref('')
const point = computed(() => parseCoordinates(coordinates.value))

function today() {
  const date = new Date()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

const form = reactive<MemoryInput>({
  title: '',
  content: '',
  eventDate: today(),
  locationName: '',
  starType: 'CLASSIC',
  tags: [],
  mediaFileIds: [],
})

const dialogVisible = computed({
  get: () => props.modelValue,
  set: (visible) => emit('update:modelValue', visible),
})

function populateForm() {
  const memory = props.memory
  Object.assign(form, {
    title: memory?.title || '',
    content: memory?.content || '',
    eventDate: memory?.eventDate || today(),
    locationName: memory?.locationName || '',
    contentVersion: memory?.contentVersion,
    latitude: memory?.latitude,
    longitude: memory?.longitude,
    starType: memory?.starType || 'CLASSIC',
    tags: memory ? [...memory.tags] : [],
    mediaFileIds: memory ? memory.media.map((item) => item.fileId) : [],
  })
  coordinates.value = coordinateText(form)
  tagsText.value = memory?.tags.join('，') || ''
  selectedFiles.value = memory?.media.map((item) => item.file) || []
}

watch(
  () => [props.modelValue, props.memory],
  ([visible]) => {
    if (visible) populateForm()
  },
  { immediate: true },
)

async function handleFiles(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (!files.length) return
  if (selectedFiles.value.length + files.length > 9) {
    ElMessage.warning('每段回忆最多添加 9 张图片')
    return
  }

  uploading.value = true
  try {
    for (const file of files) {
      if (!['image/jpeg', 'image/png', 'image/gif'].includes(file.type)) {
        ElMessage.error(`${file.name} 不是支持的图片格式`)
        continue
      }
      if (file.size > 10 * 1024 * 1024) {
        ElMessage.error(`${file.name} 超过 10MB`)
        continue
      }
      try {
        const uploaded = await uploadImage(file)
        selectedFiles.value.push(uploaded)
        form.mediaFileIds.push(uploaded.id)
      } catch (cause) {
        ElMessage.error(cause instanceof Error ? cause.message : `${file.name} 上传失败`)
      }
    }
  } finally {
    uploading.value = false
  }
}

function removeFile(index: number) {
  selectedFiles.value.splice(index, 1)
  form.mediaFileIds.splice(index, 1)
}

async function save() {
  if (submitting.value || uploading.value) return
  if (!form.title.trim()) {
    ElMessage.warning('请填写回忆标题')
    return
  }
  if (!form.eventDate) {
    ElMessage.warning('请选择回忆日期')
    return
  }
  if (!point.value) {
    ElMessage.warning('请按纬度、经度顺序填写坐标，或留空')
    return
  }
  Object.assign(form, point.value)
  const tags = tagsText.value
    .split(/[,，\s]+/)
    .map((tag) => tag.trim())
    .filter(Boolean)
  if (tags.length > 10) {
    ElMessage.warning('每段回忆最多添加 10 个标签')
    return
  }
  if (tags.some((tag) => tag.length > 50)) {
    ElMessage.warning('单个标签不能超过 50 个字符')
    return
  }
  form.tags = tags

  submitting.value = true
  try {
    const saved = props.memory
      ? await updateMemory(props.memory.id, { ...form })
      : await createMemory({ ...form })
    ElMessage.success(props.memory ? '回忆已更新' : '新的回忆已点亮')
    emit('update:modelValue', false)
    emit('saved', saved)
  } catch (cause) {
    ElMessage.error(cause instanceof Error ? cause.message : '保存失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="dialogVisible"
    class="memory-form-dialog"
    width="min(760px, calc(100vw - 32px))"
    top="5vh"
    destroy-on-close
    append-to-body
    :close-on-click-modal="false"
    :show-close="false"
  >
    <template #header>
      <header class="dialog-heading">
        <div class="heading-orbit" aria-hidden="true"><span>✦</span></div>
        <div class="heading-copy">
          <p>{{ memory ? 'EDIT MEMORY' : 'NEW MEMORY' }}</p>
          <h2>{{ memory ? '编辑回忆' : '记录新回忆' }}</h2>
          <small>{{ memory ? '让这段星光继续保持闪耀' : '把值得珍藏的一刻，放进你们的宇宙' }}</small>
        </div>
        <button type="button" class="dialog-close" aria-label="关闭回忆表单" @click="dialogVisible = false">×</button>
      </header>
    </template>

    <el-form label-position="top" class="memory-form" @submit.prevent>
      <section class="form-section">
        <div class="section-heading">
          <span class="section-index">01</span>
          <h3>星光信息</h3>
          <small>为这段回忆点亮一束光</small>
        </div>

        <el-form-item label="回忆标题" required>
          <el-input
            v-model="form.title"
            maxlength="200"
            placeholder="给这段回忆一个名字"
            class="title-input"
          />
        </el-form-item>

        <div class="form-grid">
          <el-form-item label="日期" required>
            <el-date-picker
              v-model="form.eventDate"
              type="date"
              value-format="YYYY-MM-DD"
              popper-class="memory-form-popper"
              placeholder="选择回忆日期"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="星光类型">
            <el-select v-model="form.starType" popper-class="memory-form-popper" style="width: 100%">
              <el-option label="经典星光" value="CLASSIC">
                <span class="star-option"><i class="star-dot classic" />经典星光</span>
              </el-option>
              <el-option label="暖金星光" value="GOLDEN">
                <span class="star-option"><i class="star-dot golden" />暖金星光</span>
              </el-option>
              <el-option label="玫瑰星光" value="ROSE">
                <span class="star-option"><i class="star-dot rose" />玫瑰星光</span>
              </el-option>
              <el-option label="蔚蓝星光" value="BLUE">
                <span class="star-option"><i class="star-dot blue" />蔚蓝星光</span>
              </el-option>
            </el-select>
          </el-form-item>
        </div>
      </section>

      <section class="form-section">
        <div class="section-heading">
          <span class="section-index">02</span>
          <h3>地点</h3>
          <small>可选，标记回忆发生的地方</small>
        </div>

        <el-form-item label="地点">
          <el-input v-model="form.locationName" maxlength="255" placeholder="例如：第一次旅行的海边" />
        </el-form-item>
        <el-form-item label="坐标（可选）">
          <el-input v-model="coordinates" clearable maxlength="64" placeholder="纬度, 经度" />
          <small v-if="!point" role="alert" class="coordinate-error">纬度 −90 到 90，经度 −180 到 180，用逗号分隔，最多 7 位小数。</small>
          <small v-else>坐标对空间成员可见。可粘贴十进制度坐标，清空即可移除。</small>
        </el-form-item>
      </section>

      <section class="form-section">
        <div class="section-heading">
          <span class="section-index">03</span>
          <h3>回忆内容</h3>
          <small>写下这一刻的故事</small>
        </div>

        <el-form-item label="内容" class="content-field">
          <template #label>
            <span class="label-with-count">回忆内容 <small>{{ form.content.length }} / 20000</small></span>
          </template>
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="6"
            maxlength="20000"
            placeholder="那天发生了什么？有哪些声音、气味和想记住的瞬间……"
          />
        </el-form-item>

        <el-form-item label="标签">
          <el-input v-model="tagsText" maxlength="500" placeholder="旅行，第一次，海边" />
          <small class="field-help">用逗号或空格分隔，最多 10 个标签</small>
        </el-form-item>
      </section>

      <section class="form-section media-section">
        <div class="section-heading">
          <span class="section-index">04</span>
          <h3>回忆照片</h3>
          <small>{{ selectedFiles.length }} / 9</small>
        </div>

        <input ref="fileInput" type="file" accept="image/jpeg,image/png,image/gif" multiple hidden @change="handleFiles" />
        <button
          type="button"
          class="upload-zone"
          :disabled="uploading || selectedFiles.length >= 9"
          @click="fileInput?.click()"
        >
          <span class="upload-plus" aria-hidden="true">+</span>
          <span class="upload-copy">
            <strong>{{ uploading ? '正在上传照片…' : selectedFiles.length ? '继续添加照片' : '添加照片' }}</strong>
            <small>JPEG / PNG / GIF · 单张不超过 10MB</small>
          </span>
          <span class="upload-hint">最多 9 张</span>
        </button>

        <div v-if="selectedFiles.length" class="photo-grid">
          <div v-for="(file, index) in selectedFiles" :key="file.id" class="photo-card">
            <MemoryImage :file-id="file.id" :alt="file.originalName" />
            <button type="button" class="remove-photo" :aria-label="`移除 ${file.originalName}`" @click="removeFile(index)">×</button>
            <span class="photo-name">{{ file.originalName }}</span>
          </div>
        </div>
      </section>
    </el-form>

    <template #footer>
      <footer class="dialog-footer">
        <p><span aria-hidden="true">✦</span> 星光会替你保存这一刻</p>
        <div class="footer-actions">
          <el-button class="cancel-button" @click="dialogVisible = false">取消</el-button>
          <el-button
            class="save-button"
            type="primary"
            :loading="submitting || uploading"
            :disabled="uploading"
            @click="save"
          >{{ submitting ? '正在保存…' : memory ? '保存修改' : '点亮回忆' }}</el-button>
        </div>
      </footer>
    </template>
  </el-dialog>
</template>

<style scoped lang="scss">
:global(.memory-form-dialog) {
  padding: 0;
  overflow: hidden;
  border: 1px solid rgba(216, 187, 128, 0.16);
  border-radius: 20px;
  background: #0a0e1a;
  box-shadow: 0 32px 120px rgba(0, 0, 0, 0.62), 0 0 80px rgba(66, 78, 128, 0.1);
}

:global(.memory-form-dialog .el-dialog__header),
:global(.memory-form-dialog .el-dialog__body),
:global(.memory-form-dialog .el-dialog__footer) {
  padding: 0;
  margin: 0;
}

:global(.memory-form-dialog .el-dialog__body) {
  max-height: calc(90vh - 184px);
  overflow-y: auto;
  scrollbar-color: rgba(216, 187, 128, 0.22) transparent;
  scrollbar-width: thin;
}

:global(.memory-form-dialog .el-dialog__body::-webkit-scrollbar) {
  width: 6px;
}

:global(.memory-form-dialog .el-dialog__body::-webkit-scrollbar-thumb) {
  border-radius: 999px;
  background: rgba(216, 187, 128, 0.22);
}

.dialog-heading {
  position: relative;
  display: flex;
  padding: 26px 28px 22px;
  align-items: center;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  background:
    radial-gradient(circle at 8% 20%, rgba(216, 187, 128, 0.11), transparent 32%),
    radial-gradient(circle at 92% 10%, rgba(83, 101, 161, 0.12), transparent 36%),
    #0a0e1a;
  gap: 15px;
}

.heading-orbit {
  position: relative;
  display: grid;
  width: 46px;
  height: 46px;
  flex: none;
  place-items: center;
  border: 1px solid rgba(216, 187, 128, 0.25);
  border-radius: 50%;
  background: rgba(216, 187, 128, 0.05);
  color: #e0c58f;
}

.heading-orbit::before {
  position: absolute;
  width: 60px;
  height: 22px;
  border: 1px solid rgba(216, 187, 128, 0.16);
  border-radius: 50%;
  content: '';
  transform: rotate(-24deg);
}

.heading-orbit::after {
  position: absolute;
  top: 1px;
  right: 3px;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #e0c58f;
  box-shadow: 0 0 10px rgba(216, 187, 128, 0.8);
  content: '';
}

.heading-orbit span {
  font-size: 18px;
  text-shadow: 0 0 18px rgba(216, 187, 128, 0.5);
}

.heading-copy {
  min-width: 0;
  flex: 1;
}

.heading-copy p {
  margin: 0 0 5px;
  color: #8f8268;
  font-size: 8px;
  letter-spacing: 0.24em;
}

.heading-copy h2 {
  margin: 0;
  color: #eee5d6;
  font-family: 'Songti SC', 'STSong', Georgia, serif;
  font-size: 25px;
  font-weight: 400;
  letter-spacing: 0.06em;
}

.heading-copy small {
  display: block;
  margin-top: 7px;
  color: #747f96;
  font-size: 10px;
  letter-spacing: 0.04em;
}

.dialog-close {
  display: grid;
  width: 32px;
  height: 32px;
  padding: 0;
  flex: none;
  place-items: center;
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.02);
  color: #8c96aa;
  cursor: pointer;
  font-size: 21px;
  line-height: 1;
  transition: color 180ms ease, border-color 180ms ease, background 180ms ease;
}

.dialog-close:hover {
  border-color: rgba(216, 187, 128, 0.28);
  background: rgba(216, 187, 128, 0.06);
  color: #e0c58f;
}

.memory-form {
  padding: 24px 28px 28px;
  background:
    radial-gradient(circle at 100% 35%, rgba(55, 69, 116, 0.08), transparent 34%),
    #0a0e1a;
}

.memory-form .coordinate-error { color: #ffadab; }

.form-section + .form-section {
  margin-top: 25px;
  padding-top: 23px;
  border-top: 1px solid rgba(255, 255, 255, 0.055);
}

.section-heading {
  display: flex;
  margin-bottom: 17px;
  align-items: center;
  gap: 10px;
}

.section-index {
  display: grid;
  width: 25px;
  height: 25px;
  place-items: center;
  border: 1px solid rgba(216, 187, 128, 0.17);
  border-radius: 50%;
  color: #b7a37f;
  font-family: Georgia, serif;
  font-size: 9px;
}

.section-heading h3 {
  margin: 0;
  color: #ded8cc;
  font-family: 'Songti SC', 'STSong', Georgia, serif;
  font-size: 15px;
  font-weight: 400;
  letter-spacing: 0.08em;
}

.section-heading > small {
  margin-left: auto;
  color: #5f6a81;
  font-size: 9px;
  letter-spacing: 0.04em;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.memory-form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.memory-form :deep(.el-form-item:last-child) {
  margin-bottom: 0;
}

.memory-form :deep(.el-form-item__label) {
  padding: 0 0 8px;
  color: #aab2c2;
  font-size: 11px;
  font-weight: 500;
  line-height: 1.4;
}

.memory-form :deep(.el-form-item__label.is-required::before) {
  margin-right: 4px;
  color: #d8bb80;
  content: '*';
}

.memory-form :deep(.el-input__wrapper) {
  min-height: 43px;
  padding: 4px 12px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  border-radius: 10px;
  background: rgba(2, 5, 12, 0.42);
  box-shadow: none;
  transition: border-color 180ms ease, background 180ms ease, box-shadow 180ms ease;
}

.memory-form :deep(.el-input__wrapper:hover) {
  border-color: rgba(216, 187, 128, 0.24);
  background: rgba(4, 7, 16, 0.62);
}

.memory-form :deep(.el-input__wrapper.is-focus) {
  border-color: rgba(216, 187, 128, 0.52);
  background: rgba(5, 8, 18, 0.72);
  box-shadow: 0 0 0 3px rgba(216, 187, 128, 0.07);
}

.memory-form :deep(.el-input__inner) {
  height: 35px;
  color: #e4e6ee;
  caret-color: #d8bb80;
  font-size: 13px;
}

.memory-form :deep(.el-input__inner::placeholder) {
  color: #59647a;
}

.title-input :deep(.el-input__inner) {
  color: #f0e9dc;
  font-family: 'Songti SC', 'STSong', Georgia, serif;
  font-size: 16px;
  letter-spacing: 0.03em;
}

.memory-form :deep(.el-input__prefix),
.memory-form :deep(.el-input__suffix),
.memory-form :deep(.el-select__caret) {
  color: #8f8268;
}

.memory-form :deep(.el-textarea__inner) {
  min-height: 152px;
  padding: 12px 14px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  border-radius: 12px;
  outline: none;
  background: rgba(2, 5, 12, 0.42);
  box-shadow: none;
  color: #d7dcea;
  font-family: inherit;
  font-size: 13px;
  line-height: 1.85;
  resize: vertical;
  transition: border-color 180ms ease, background 180ms ease, box-shadow 180ms ease;
}

.memory-form :deep(.el-textarea__inner:hover) {
  border-color: rgba(216, 187, 128, 0.24);
}

.memory-form :deep(.el-textarea__inner:focus) {
  border-color: rgba(216, 187, 128, 0.52);
  background: rgba(5, 8, 18, 0.72);
  box-shadow: 0 0 0 3px rgba(216, 187, 128, 0.07);
}

.memory-form :deep(.el-textarea__inner::placeholder) {
  color: #59647a;
}

.label-with-count {
  display: flex;
  width: 100%;
  align-items: center;
  justify-content: space-between;
}

.label-with-count small {
  color: #59647a;
  font-size: 9px;
  font-weight: 400;
}

.field-help {
  display: block;
  margin-top: 7px;
  color: #626d84;
  font-size: 9px;
}

.star-option {
  display: inline-flex;
  align-items: center;
  color: #c9d0de;
  gap: 8px;
}

.star-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  box-shadow: 0 0 9px currentColor;
}

.star-dot.classic {
  background: #c9d9ff;
  color: #c9d9ff;
}

.star-dot.golden {
  background: #f2cf8c;
  color: #f2cf8c;
}

.star-dot.rose {
  background: #efa6b9;
  color: #efa6b9;
}

.star-dot.blue {
  background: #78d9ef;
  color: #78d9ef;
}

.upload-zone {
  display: flex;
  width: 100%;
  min-height: 88px;
  padding: 16px 18px;
  align-items: center;
  border: 1px dashed rgba(216, 187, 128, 0.24);
  border-radius: 14px;
  background:
    radial-gradient(circle at 12% 50%, rgba(216, 187, 128, 0.07), transparent 34%),
    rgba(4, 7, 16, 0.38);
  color: #d8bb80;
  cursor: pointer;
  gap: 14px;
  text-align: left;
  transition: border-color 180ms ease, background 180ms ease, transform 180ms ease;
}

.upload-zone:hover:not(:disabled) {
  border-color: rgba(216, 187, 128, 0.5);
  background:
    radial-gradient(circle at 12% 50%, rgba(216, 187, 128, 0.11), transparent 38%),
    rgba(6, 9, 19, 0.62);
  transform: translateY(-1px);
}

.upload-zone:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.upload-plus {
  display: grid;
  width: 38px;
  height: 38px;
  flex: none;
  place-items: center;
  border: 1px solid rgba(216, 187, 128, 0.2);
  border-radius: 50%;
  background: rgba(216, 187, 128, 0.06);
  font-family: Georgia, serif;
  font-size: 23px;
  font-weight: 300;
}

.upload-copy {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 6px;
}

.upload-copy strong {
  color: #d9d3c7;
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.04em;
}

.upload-copy small {
  color: #626d84;
  font-size: 9px;
}

.upload-hint {
  color: #726c61;
  font-size: 9px;
  white-space: nowrap;
}

.photo-grid {
  display: grid;
  margin-top: 14px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.photo-card {
  position: relative;
  overflow: hidden;
  aspect-ratio: 4 / 3;
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 12px;
  background: #070a13;
}

.photo-card :deep(img),
.photo-card :deep(.image-error) {
  width: 100%;
  height: 100%;
  min-height: 0;
  object-fit: cover;
  transition: transform 240ms ease;
}

.photo-card:hover :deep(img) {
  transform: scale(1.035);
}

.remove-photo {
  position: absolute;
  top: 8px;
  right: 8px;
  display: grid;
  width: 25px;
  height: 25px;
  padding: 0;
  place-items: center;
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 50%;
  background: rgba(5, 8, 16, 0.78);
  color: #e7e9ef;
  cursor: pointer;
  font-size: 17px;
  line-height: 1;
  backdrop-filter: blur(8px);
}

.remove-photo:hover {
  border-color: rgba(216, 187, 128, 0.4);
  color: #e0c58f;
}

.photo-name {
  position: absolute;
  right: 0;
  bottom: 0;
  left: 0;
  overflow: hidden;
  padding: 22px 10px 9px;
  background: linear-gradient(transparent, rgba(3, 5, 11, 0.88));
  color: #c4cada;
  font-size: 9px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.dialog-footer {
  display: flex;
  padding: 16px 28px;
  align-items: center;
  justify-content: space-between;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(7, 10, 20, 0.88);
  gap: 16px;
}

.dialog-footer p {
  display: flex;
  margin: 0;
  align-items: center;
  color: #6f778b;
  font-size: 9px;
  letter-spacing: 0.06em;
  gap: 7px;
}

.dialog-footer p span {
  color: #b7a37f;
}

.footer-actions {
  display: flex;
  flex: none;
  gap: 10px;
}

.footer-actions :deep(.el-button) {
  height: 40px;
  padding: 0 20px;
  border-radius: 999px;
  font-size: 11px;
  letter-spacing: 0.06em;
}

.cancel-button.el-button {
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(255, 255, 255, 0.025);
  color: #9aa4b9;
}

.cancel-button.el-button:hover {
  border-color: rgba(216, 187, 128, 0.24);
  background: rgba(216, 187, 128, 0.05);
  color: #d8c7a5;
}

.save-button.el-button--primary {
  min-width: 116px;
  border: 1px solid rgba(240, 215, 164, 0.55);
  background: linear-gradient(135deg, #e4ca94, #c9aa70);
  box-shadow: 0 8px 24px rgba(216, 187, 128, 0.16);
  color: #1b1822;
  font-weight: 600;
}

.save-button.el-button--primary:hover {
  border-color: #f1dcaf;
  background: linear-gradient(135deg, #ecd6a7, #d6b77f);
  box-shadow: 0 10px 28px rgba(216, 187, 128, 0.24);
  color: #15121b;
  transform: translateY(-1px);
}

.save-button.el-button--primary.is-disabled {
  opacity: 0.58;
  transform: none;
}

:global(.memory-form-popper.el-popper) {
  border: 1px solid rgba(216, 187, 128, 0.16);
  border-radius: 12px;
  background: #0d1220;
  box-shadow: 0 18px 60px rgba(0, 0, 0, 0.46);
}

:global(.memory-form-popper .el-popper__arrow::before) {
  border: 1px solid rgba(216, 187, 128, 0.16) !important;
  background: #0d1220 !important;
}

:global(.memory-form-popper .el-select-dropdown__item) {
  color: #aeb7c9;
}

:global(.memory-form-popper .el-select-dropdown__item.is-hovering) {
  background: rgba(216, 187, 128, 0.07);
}

:global(.memory-form-popper .el-select-dropdown__item.is-selected) {
  color: #e0c58f;
}

:global(.memory-form-popper .el-date-picker) {
  border: 1px solid rgba(216, 187, 128, 0.13);
  border-radius: 12px;
  background: #0d1220;
  color: #b8c0d1;
}

:global(.memory-form-popper .el-date-picker__header-label),
:global(.memory-form-popper .el-date-table th) {
  color: #c8cfdd;
}

:global(.memory-form-popper .el-date-table td) {
  color: #8f99ae;
}

:global(.memory-form-popper .el-date-table td.today span) {
  color: #e0c58f;
}

:global(.memory-form-popper .el-date-table td.current:not(.disabled) span) {
  border-radius: 6px;
  background: #d8bb80;
  color: #171526;
}

:global(.memory-form-popper .el-date-table:not(.el-date-table--week) td:not(.current):not(.disabled):hover span) {
  border-radius: 6px;
  background: rgba(216, 187, 128, 0.1);
  color: #e0c58f;
}

@media (max-width: 640px) {
  :global(.memory-form-dialog) {
    top: 2vh !important;
    width: calc(100vw - 20px) !important;
    border-radius: 16px;
  }

  :global(.memory-form-dialog .el-dialog__body) {
    max-height: calc(96vh - 178px);
  }

  .dialog-heading {
    padding: 20px;
  }

  .heading-orbit {
    width: 40px;
    height: 40px;
  }

  .heading-orbit::before {
    width: 52px;
    height: 19px;
  }

  .heading-copy h2 {
    font-size: 22px;
  }

  .heading-copy small,
  .section-heading > small {
    display: none;
  }

  .memory-form {
    padding: 20px;
  }

  .form-grid {
    grid-template-columns: 1fr;
    gap: 0;
  }

  .upload-zone {
    padding: 14px;
  }

  .upload-hint {
    display: none;
  }

  .photo-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .dialog-footer {
    padding: 14px 20px;
  }

  .dialog-footer p {
    display: none;
  }

  .footer-actions {
    width: 100%;
  }

  .footer-actions :deep(.el-button) {
    flex: 1;
  }
}

@media (prefers-reduced-motion: reduce) {
  .dialog-close,
  .upload-zone,
  .photo-card :deep(img),
  .save-button.el-button--primary {
    transition: none;
  }
}
</style>
