import { ApiError, getStoredToken, refreshAccessToken, upload } from './http'
import type { FileInfo } from '@/types/api'

export function uploadImage(file: File): Promise<FileInfo> {
  const formData = new FormData()
  formData.append('file', file)
  return upload<FileInfo>('/files', formData)
}

export function uploadAvatar(file: File): Promise<FileInfo> {
  const formData = new FormData()
  formData.append('file', file)
  return upload<FileInfo>('/files/avatar', formData)
}

export function fetchFileBlob(id: number): Promise<Blob> {
  return fetchImageBlob(`/api/files/${id}`)
}

export function fetchThumbnail(id: number, size: 256 | 512, signal: AbortSignal): Promise<Blob> {
  return fetchImageBlob(`/api/files/${id}/thumbnail?size=${size}`, signal)
}

async function fetchImageBlob(url: string, signal?: AbortSignal): Promise<Blob> {
  const fetchImage = () => {
    const token = getStoredToken()
    return fetch(url, {
      signal,
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    })
  }
  let response = await fetchImage()
  if (response.status === 401) {
    await refreshAccessToken()
    response = await fetchImage()
  }
  if (!response.ok) {
    let message = '图片加载失败'
    try {
      const body = await response.json()
      message = body.message || message
    } catch {
      message = '图片加载失败'
    }
    throw new ApiError(message, response.status)
  }
  return response.blob()
}
