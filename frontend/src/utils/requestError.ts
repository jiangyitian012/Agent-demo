export function getRequestErrorMessage(error: unknown, fallback: string) {
  if (typeof error === 'string' && error.trim()) {
    return normalizeUserMessage(error.trim(), fallback)
  }

  if (!error || typeof error !== 'object') {
    return fallback
  }

  const maybeAxiosError = error as {
    response?: {
      data?: {
        message?: unknown
      }
    }
    message?: unknown
  }
  const responseMessage = maybeAxiosError.response?.data?.message
  if (typeof responseMessage === 'string' && responseMessage.trim()) {
    return normalizeUserMessage(responseMessage.trim(), fallback)
  }

  const errorMessage = maybeAxiosError.message
  if (
    typeof errorMessage === 'string' &&
    errorMessage.trim() &&
    !/^Request failed with status code/i.test(errorMessage.trim())
  ) {
    return normalizeUserMessage(errorMessage.trim(), fallback)
  }

  return fallback
}

export function normalizeUserMessage(message: string | undefined | null, fallback: string) {
  const text = String(message || '').trim()
  if (!text) {
    return fallback
  }
  if (/^Request failed with status code/i.test(text)) {
    return fallback
  }
  return /[A-Za-z]{3,}/.test(text) && !/[\u4e00-\u9fff]/.test(text) ? fallback : text
}
