// datetime-local 使用本地墙钟时间，选择器的精度为分钟。
export function nextMeetingMinute() {
  const date = new Date()
  date.setMinutes(date.getMinutes() + 1, 0, 0)
  const pad = value => String(value).padStart(2, '0')
  return [date.getFullYear(), pad(date.getMonth() + 1), pad(date.getDate())].join('-')
    + 'T' + pad(date.getHours()) + ':' + pad(date.getMinutes())
}
