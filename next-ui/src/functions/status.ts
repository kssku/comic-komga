export type StatusTone = 'success' | 'primary' | 'info' | 'warning' | 'error' | 'neutral'

export function downloadStateTone(state?: string): StatusTone {
  switch (state) {
    case 'Done':
      return 'success'
    case 'Running':
      return 'primary'
    case 'Queued':
      return 'info'
    case 'Failed':
      return 'error'
    case 'Cancelled':
      return 'neutral'
    default:
      return 'neutral'
  }
}

export function mediaStatusTone(status?: string): StatusTone {
  switch (status) {
    case 'READY':
      return 'success'
    case 'UNKNOWN':
      return 'warning'
    case 'ERROR':
      return 'error'
    case 'UNSUPPORTED':
      return 'neutral'
    default:
      return 'neutral'
  }
}
