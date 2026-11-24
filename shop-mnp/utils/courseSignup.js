/**
 * 课程报名阶段
 * - not_start：未到报名开始日
 * - closed：已过报名截止日，或无截止日且管理员已结束
 * - open：可报名
 *
 * 截止当天仍可报名；截止日以北京时间为准，开课日不参与截止判断。
 */
function pad2(n) {
	return n < 10 ? '0' + n : '' + n
}

export function toDateKey(value) {
	if (value === null || value === undefined || value === '') return ''
	if (value instanceof Date && Number.isFinite(value.getTime())) {
		return `${value.getFullYear()}-${pad2(value.getMonth() + 1)}-${pad2(value.getDate())}`
	}
	const raw = String(value).trim()
	const matched = raw.match(/(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})/)
	if (!matched) return ''
	return `${matched[1]}-${pad2(Number(matched[2]))}-${pad2(Number(matched[3]))}`
}

export function getTodayKey(now = new Date()) {
	const timestamp = new Date(now).getTime()
	const d = new Date(timestamp + 8 * 60 * 60 * 1000)
	if (!Number.isFinite(d.getTime())) return ''
	return `${d.getUTCFullYear()}-${pad2(d.getUTCMonth() + 1)}-${pad2(d.getUTCDate())}`
}

export function getCourseSignupPhase(ext = {}, now = new Date()) {
	const today = getTodayKey(now)
	if (!today) return 'open'

	const endKey = toDateKey(ext.signupEnd)
	if (endKey ? today > endKey : ext.signupClosed === true) {
		return 'closed'
	}

	const startKey = toDateKey(ext.signupStart)
	if (startKey && today < startKey) {
		return 'not_start'
	}

	return 'open'
}

export function getCourseSignupPhaseText(phase) {
	if (phase === 'not_start') return '报名尚未开始'
	if (phase === 'closed') return '已结束'
	return '报名中'
}

export function getCourseApplyButtonText(phase) {
	if (phase === 'not_start') return '报名尚未开始'
	if (phase === 'closed') return '已结束'
	return '立即报名'
}

export function canApplyCourse(ext = {}, now = new Date()) {
	return getCourseSignupPhase(ext, now) === 'open'
}
