import Cookies from 'js-cookie'
import { defineAsyncComponent } from 'vue'
import ElementPlus from 'element-plus'
import locale from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import '@/assets/styles/element-ui.scss'
import 'virtual:svg-icons-register'
import '@/assets/styles/admin-editorial.css'
import plugins from './index'
import SvgIcon from '@/components/SvgIcon'
import elementIcons from '@/components/SvgIcon/svgicon'
import DictTag from '@/components/DictTag'
import FileUpload from '@/components/FileUpload'
import ImagePreview from '@/components/ImagePreview'
import ImageUpload from '@/components/ImageUpload'
import Pagination from '@/components/Pagination'
import RightToolbar from '@/components/RightToolbar'
import { getConfigKey } from '@/api/system/config'
import { useDict } from '@/utils/dict'
import { addDateRange, handleTree, parseTime, resetForm, selectDictLabel, selectDictLabels } from '@/utils/lxq'
import { download } from '@/utils/request'

export default function installAdminUi(app) {
  Object.assign(app.config.globalProperties, {
    addDateRange, download, getConfigKey, handleTree, parseTime, resetForm, selectDictLabel, selectDictLabels, useDict,
  })

  app.component('DictTag', DictTag)
  app.component('Editor', defineAsyncComponent(() => import('@/components/Editor/index.vue')))
  app.component('FileUpload', FileUpload)
  app.component('ImagePreview', ImagePreview)
  app.component('ImageUpload', ImageUpload)
  app.component('Pagination', Pagination)
  app.component('RightToolbar', RightToolbar)
  app.component('svg-icon', SvgIcon)

  app.use(plugins)
  app.use(elementIcons)
  app.use(ElementPlus, { locale, size: Cookies.get('size') || 'default' })
}
