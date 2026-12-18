import { createLogger } from '@/utils/logger'

/**
 * 日期时间工具函数。
 */

const dateLogger = createLogger('日期时间')

function pad(value: number): string {
  return String(value).padStart(2, '0')
}

function parseDate(dateString?: string): Date | null {
  if (!dateString) return null
  const date = new Date(dateString)
  return Number.isNaN(date.getTime()) ? null : date
}

/**
 * 将日期字符串格式化为本地日期。
 */
export function formatDate(dateString?: string, defaultValue: string = '-'): string {
  const date = parseDate(dateString)
  if (!date) return defaultValue
  try {
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
  } catch (error) {
    dateLogger.error('日期格式化失败', { error })
    return defaultValue
  }
}

/**
 * 将日期字符串格式化为本地日期时间。
 */
export function formatDateTime(dateString?: string, defaultValue: string = '-'): string {
  const date = parseDate(dateString)
  if (!date) return defaultValue
  try {
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
  } catch (error) {
    dateLogger.error('日期时间格式化失败', { error })
    return defaultValue
  }
}

/**
 * 获取相对时间描述。
 */
export function getRelativeTime(dateString?: string): string {
  if (!dateString) return '-'

  try {
    const now = Date.now()
    const date = new Date(dateString).getTime()
    const diff = now - date

    const seconds = Math.floor(diff / 1000)
    const minutes = Math.floor(seconds / 60)
    const hours = Math.floor(minutes / 60)
    const days = Math.floor(hours / 24)

    if (seconds < 60) return '刚刚'
    if (minutes < 60) return `${minutes}分钟前`
    if (hours < 24) return `${hours}小时前`
    if (days < 7) return `${days}天前`

    return formatDate(dateString)
  } catch (error) {
    dateLogger.error('相对时间计算失败', { error })
    return '-'
  }
}
