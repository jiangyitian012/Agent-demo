import {
  ApiOutlined, BankOutlined, BookOutlined, ControlOutlined, DatabaseOutlined,
  FileTextOutlined, KeyOutlined, RobotOutlined, SafetyCertificateOutlined, SwapOutlined,
  TeamOutlined, ThunderboltOutlined
} from '@ant-design/icons-vue'

/** 主菜单和页面标题共享相同的图标，以页面编码关联。 */
export const icons = {
  models: ControlOutlined, agents: RobotOutlined, tools: ApiOutlined,
  skills: ThunderboltOutlined, prompts: FileTextOutlined, knowledge: BookOutlined,
  'memory-libraries': DatabaseOutlined, tenants: BankOutlined, members: TeamOutlined,
  roles: SafetyCertificateOutlined, permissions: KeyOutlined, migration: SwapOutlined
}
