import { Alert, Button, Checkbox, Form, Input, Modal, Popconfirm, Radio, Select, Space, Spin } from 'ant-design-vue'

/** 记忆挂载和资源页面共享基础表单控件，父组件会注册自己的分组和选项。 */
export function install(app) {
  for (const control of [Alert, Button, Checkbox, Form, Input, Modal, Popconfirm, Radio, Select, Space, Spin]) {
    app.use(control)
  }
}
