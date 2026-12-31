import {
  Card, Collapse, Descriptions, Drawer, Empty, InputNumber, List, PageHeader,
  Pagination, Progress, Switch, Table, Tabs, Tag, Tooltip, Typography, Upload
} from 'ant-design-vue'

/** 进入知识库或记忆库时再下载列表、详情和上传控件。智能体的记忆挂载不依赖这组控件。 */
export function install(app) {
  const components = [
    Card, Collapse, Descriptions, Drawer, Empty, InputNumber, List, PageHeader,
    Pagination, Progress, Switch, Table, Tabs, Tag, Tooltip, Typography, Upload
  ]
  for (const component of components) app.use(component)
}
