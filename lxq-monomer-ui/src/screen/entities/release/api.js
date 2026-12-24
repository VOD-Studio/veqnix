import { authApi } from '@/screen/shared/api/request'

export const fetchReleaseNotes = () => authApi.get('/system/release/notes')
export const ackReleaseNote = (version) => authApi.post(`/system/release/notes/${encodeURIComponent(version)}/ack`)
