import { Capacitor, registerPlugin } from '@capacitor/core'

export interface DeviceMediaItem {
  id: string
  name: string
  size: number
  date: number
  mimeType: string
  type: 'photo' | 'video'
  uri: string
  thumbnail?: string
  duration?: number
  width?: number
  height?: number
  orientation?: number
}

export interface MediaPermissionStatus {
  granted: boolean
  status: 'granted' | 'denied' | 'prompt'
}

export interface DeviceStorageSummary {
  photosCount: number
  photosBytes: number
  videosCount: number
  videosBytes: number
}

export interface NativeDeviceMediaPlugin {
  checkMediaPermissions(): Promise<MediaPermissionStatus>
  requestMediaPermissions(): Promise<MediaPermissionStatus>
  getStorageSummary(): Promise<DeviceStorageSummary>
  getDeviceMedia(options?: {
    type?: 'all' | 'images' | 'videos'
    limit?: number
    includeThumbnails?: boolean
  }): Promise<{
    images: DeviceMediaItem[]
    videos: DeviceMediaItem[]
  }>
  readMediaFile(options: { uri: string }): Promise<{ data: string; size: number }>
  getMediaPreview(options: {
    uri: string
    id?: string
    type?: 'photo' | 'video'
    size?: number
    orientation?: number
    maxSize?: number
  }): Promise<{ thumbnail?: string }>
  shareZipFile(options: { data: string; filename: string; title?: string }): Promise<{ success: boolean }>
  saveZipFile(options: { data: string; filename: string }): Promise<{ success: boolean; path?: string }>
}

function toRenderableThumbnailUrl(thumbnail?: string): string | undefined {
  if (!thumbnail) return undefined
  if (
    thumbnail.startsWith('data:') ||
    thumbnail.startsWith('http://') ||
    thumbnail.startsWith('https://') ||
    thumbnail.startsWith('blob:')
  ) {
    return thumbnail
  }
  return Capacitor.isNativePlatform() ? Capacitor.convertFileSrc(thumbnail) : thumbnail
}

export const NativeDeviceMedia = registerPlugin<NativeDeviceMediaPlugin>('DeviceMedia')

// Web in-memory / session storage fallback for development and browsers
const WEB_STORAGE_KEY = 'memento_web_media_items'

function getWebStoredMedia(): { images: DeviceMediaItem[]; videos: DeviceMediaItem[] } {
  if (typeof window === 'undefined') return { images: [], videos: [] }
  try {
    const raw = sessionStorage.getItem(WEB_STORAGE_KEY)
    if (raw) {
      return JSON.parse(raw)
    }
  } catch {
    // ignore
  }
  return { images: [], videos: [] }
}

function saveWebStoredMedia(data: { images: DeviceMediaItem[]; videos: DeviceMediaItem[] }): void {
  if (typeof window === 'undefined') return
  try {
    sessionStorage.setItem(WEB_STORAGE_KEY, JSON.stringify(data))
  } catch {
    // ignore
  }
}

const MEDIA_PERMISSION_CACHE_KEY = 'memento_media_permission_granted'

/**
 * Get synchronously cached media permission status to avoid banner flickering.
 */
export function getCachedMediaPermission(): MediaPermissionStatus {
  if (typeof window === 'undefined') return { granted: false, status: 'prompt' }
  try {
    const cached = localStorage.getItem(MEDIA_PERMISSION_CACHE_KEY)
    if (cached === 'true') {
      return { granted: true, status: 'granted' }
    }
  } catch {
    // ignore
  }
  return { granted: false, status: 'prompt' }
}

/**
 * Check whether device media permission is granted.
 */
export async function checkMediaPermission(): Promise<MediaPermissionStatus> {
  if (Capacitor.isNativePlatform()) {
    try {
      const res = await NativeDeviceMedia.checkMediaPermissions()
      if (res && res.granted) {
        try { localStorage.setItem(MEDIA_PERMISSION_CACHE_KEY, 'true') } catch {}
      }
      return res
    } catch (err) {
      console.warn('Native checkMediaPermissions error:', err)
      const cached = getCachedMediaPermission()
      return cached.granted ? cached : { granted: false, status: 'prompt' }
    }
  }

  // On Web: granted if we have already accepted in this session or permission query
  if (typeof navigator !== 'undefined' && 'permissions' in navigator) {
    try {
      try { localStorage.setItem(MEDIA_PERMISSION_CACHE_KEY, 'true') } catch {}
      return { granted: true, status: 'granted' }
    } catch {
      // ignore
    }
  }
  return { granted: true, status: 'granted' }
}

/**
 * Request device photos and videos permission.
 * Triggers native OS dialog on Android/iOS.
 */
export async function requestMediaPermission(): Promise<MediaPermissionStatus> {
  if (Capacitor.isNativePlatform()) {
    try {
      const res = await NativeDeviceMedia.requestMediaPermissions()
      if (res && res.granted) {
        try { localStorage.setItem(MEDIA_PERMISSION_CACHE_KEY, 'true') } catch {}
      }
      return res
    } catch (err) {
      console.error('Native requestMediaPermissions error:', err)
      return { granted: false, status: 'denied' }
    }
  }

  // Web environment always ready for file input selection
  try { localStorage.setItem(MEDIA_PERMISSION_CACHE_KEY, 'true') } catch {}
  return { granted: true, status: 'granted' }
}

/**
 * Efficiently retrieve device media storage summary (total count and bytes)
 * without loading heavy thumbnail bitmaps into memory.
 */
export async function getDeviceStorageSummary(): Promise<DeviceStorageSummary> {
  if (Capacitor.isNativePlatform()) {
    try {
      const res = await NativeDeviceMedia.getStorageSummary()
      return {
        photosCount: res.photosCount || 0,
        photosBytes: res.photosBytes || 0,
        videosCount: res.videosCount || 0,
        videosBytes: res.videosBytes || 0,
      }
    } catch (err) {
      console.warn('Native getStorageSummary failed, fallback to counting:', err)
    }
  }

  // Web fallback: calculate from web-stored media
  const webData = getWebStoredMedia()
  let photosCount = webData.images.length
  let photosBytes = 0
  for (const img of webData.images) {
    photosBytes += img.size || 0
  }
  let videosCount = webData.videos.length
  let videosBytes = 0
  for (const vid of webData.videos) {
    videosBytes += vid.size || 0
  }

  return { photosCount, photosBytes, videosCount, videosBytes }
}

/**
 * Retrieve device media items (images and/or videos).
 */
export async function getDeviceMedia(
  type: 'all' | 'images' | 'videos' = 'all',
  limit: number = 100,
  includeThumbnails = true
): Promise<{ images: DeviceMediaItem[]; videos: DeviceMediaItem[] }> {
  if (Capacitor.isNativePlatform()) {
    try {
      const res = await NativeDeviceMedia.getDeviceMedia({ type, limit, includeThumbnails })
      return {
        images: (res.images || []).map((item) => ({
          ...item,
          thumbnail: toRenderableThumbnailUrl(item.thumbnail),
        })),
        videos: (res.videos || []).map((item) => ({
          ...item,
          thumbnail: toRenderableThumbnailUrl(item.thumbnail),
        })),
      }
    } catch (err) {
      console.error('Native getDeviceMedia failed:', err)
      return { images: [], videos: [] }
    }
  }

  // Web fallback: returns media stored in session or user-selected
  const webData = getWebStoredMedia()
  return {
    images: type === 'videos' ? [] : webData.images,
    videos: type === 'images' ? [] : webData.videos,
  }
}

/**
 * Extract photo/video capture date from filename patterns or fallback timestamp.
 * Handles patterns like IMG_20261012_143000, PXL_20261012_..., 2026-10-12_..., etc.
 */
export function parseMediaCaptureDate(filename: string, fallbackTimestamp?: number): number {
  try {
    // Match YYYYMMDD_HHMMSS or YYYY-MM-DD
    const match1 = filename.match(/(?:IMG_|VID_|PXL_|)?(\d{4})(\d{2})(\d{2})[_-](\d{2})(\d{2})(\d{2})/)
    if (match1) {
      const year = parseInt(match1[1] ?? '0', 10)
      const month = parseInt(match1[2] ?? '1', 10) - 1
      const day = parseInt(match1[3] ?? '1', 10)
      const hour = parseInt(match1[4] ?? '0', 10)
      const minute = parseInt(match1[5] ?? '0', 10)
      const second = parseInt(match1[6] ?? '0', 10)
      const d = new Date(year, month, day, hour, minute, second)
      if (!isNaN(d.getTime())) return d.getTime()
    }

    const matchDateOnly = filename.match(/(\d{4})[-_](\d{2})[-_](\d{2})/)
    if (matchDateOnly) {
      const year = parseInt(matchDateOnly[1] ?? '0', 10)
      const month = parseInt(matchDateOnly[2] ?? '1', 10) - 1
      const day = parseInt(matchDateOnly[3] ?? '1', 10)
      const d = new Date(year, month, day, 12, 0, 0)
      if (!isNaN(d.getTime())) return d.getTime()
    }
  } catch {
    // ignore
  }

  return fallbackTimestamp && fallbackTimestamp > 0 ? fallbackTimestamp : Date.now()
}

/**
 * Generate a compressed image thumbnail asynchronously using offscreen canvas.
 */
export function generateImageThumbnail(dataUrl: string, maxDimension = 640): Promise<string> {
  return new Promise((resolve) => {
    if (typeof window === 'undefined') return resolve(dataUrl)

    const img = new Image()
    img.crossOrigin = 'anonymous'
    img.onload = () => {
      try {
        let width = img.width
        let height = img.height
        if (width > height) {
          if (width > maxDimension) {
            height = Math.round((height * maxDimension) / width)
            width = maxDimension
          }
        } else {
          if (height > maxDimension) {
            width = Math.round((width * maxDimension) / height)
            height = maxDimension
          }
        }

        const canvas = document.createElement('canvas')
        canvas.width = width
        canvas.height = height
        const ctx = canvas.getContext('2d')
        if (!ctx) return resolve(dataUrl)

        ctx.drawImage(img, 0, 0, width, height)
        const thumb = canvas.toDataURL('image/jpeg', 0.85)
        resolve(thumb)
      } catch {
        resolve(dataUrl)
      }
    }
    img.onerror = () => resolve(dataUrl)
    img.src = dataUrl
  })
}

/**
 * Read raw bytes of a media item across platforms (Android native content URI, Data URL, Blob, or fallback).
 */
export async function readDeviceMediaBytes(item: {
  uri: string
  name: string
  thumbnail?: string
}): Promise<Uint8Array> {
  // 1. If native platform with content:// or file:// URI, use native bridge
  if (Capacitor.isNativePlatform() && item.uri && (item.uri.startsWith('content://') || item.uri.startsWith('file://'))) {
    try {
      const res = await NativeDeviceMedia.readMediaFile({ uri: item.uri })
      if (res && res.data) {
        const binary = atob(res.data)
        const bytes = new Uint8Array(binary.length)
        for (let i = 0; i < binary.length; i++) {
          bytes[i] = binary.charCodeAt(i)
        }
        return bytes
      }
    } catch (err) {
      console.warn('Native readMediaFile failed for ' + item.name + ', trying fallback:', err)
    }
  }

  // 2. If data URL, decode base64 directly
  if (item.uri && item.uri.startsWith('data:')) {
    try {
      const comma = item.uri.indexOf(',')
      const base64 = item.uri.slice(comma + 1)
      const binary = atob(base64)
      const bytes = new Uint8Array(binary.length)
      for (let i = 0; i < binary.length; i++) {
        bytes[i] = binary.charCodeAt(i)
      }
      return bytes
    } catch {
      // ignore
    }
  }

  // 3. Try standard fetch (blob: or http: or local paths)
  if (item.uri && (item.uri.startsWith('blob:') || item.uri.startsWith('http://') || item.uri.startsWith('https://') || item.uri.startsWith('/'))) {
    try {
      const res = await fetch(item.uri)
      if (res.ok) {
        const buf = await res.arrayBuffer()
        return new Uint8Array(buf)
      }
    } catch (fetchErr) {
      console.warn('Fetch failed for uri ' + item.uri + ':', fetchErr)
    }
  }

  // 4. Fallback to thumbnail base64 if available
  if (item.thumbnail && item.thumbnail.startsWith('data:')) {
    try {
      const comma = item.thumbnail.indexOf(',')
      const base64 = item.thumbnail.slice(comma + 1)
      const binary = atob(base64)
      const bytes = new Uint8Array(binary.length)
      for (let i = 0; i < binary.length; i++) {
        bytes[i] = binary.charCodeAt(i)
      }
      return bytes
    } catch {
      // ignore
    }
  }

  // 5. Ultimate fallback: Return informative metadata placeholder text so ZIP never crashes
  const encoder = new TextEncoder()
  return encoder.encode(
    `Memento Media Placeholder\nFilename: ${item.name}\nSource URI: ${item.uri}\nOffline item preserved.\n`
  )
}

/**
 * Add picked files on Web platform to the local media store.
 */
export function addWebMediaItems(files: FileList | File[]): Promise<DeviceMediaItem[]> {
  return new Promise((resolve) => {
    const results: DeviceMediaItem[] = []
    const fileArray = Array.from(files)
    if (fileArray.length === 0) return resolve([])

    let processed = 0

    fileArray.forEach((file) => {
      const isVideo = file.type.startsWith('video/')
      const isImage = file.type.startsWith('image/')
      if (!isVideo && !isImage) {
        processed++
        if (processed === fileArray.length) resolve(results)
        return
      }

      const reader = new FileReader()
      reader.onload = async () => {
        const dataUrl = reader.result as string
        const parsedDate = parseMediaCaptureDate(file.name, file.lastModified)

        let thumbnail: string | undefined = undefined
        if (isImage) {
          try {
            thumbnail = await generateImageThumbnail(dataUrl, 640)
          } catch {
            thumbnail = dataUrl
          }
        }

        const item: DeviceMediaItem = {
          id: `web_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
          name: file.name,
          size: file.size,
          date: parsedDate,
          mimeType: file.type,
          type: isVideo ? 'video' : 'photo',
          uri: dataUrl,
          thumbnail,
        }
        results.push(item)
        processed++

        if (processed === fileArray.length) {
          const current = getWebStoredMedia()
          results.forEach((it) => {
            if (it.type === 'photo') current.images.unshift(it)
            else current.videos.unshift(it)
          })
          saveWebStoredMedia(current)
          resolve(results)
        }
      }
      reader.onerror = () => {
        processed++
        if (processed === fileArray.length) resolve(results)
      }
      reader.readAsDataURL(file)
    })
  })
}

/**
 * Retrieve a crisp high-resolution cached preview URL for a device media item.
 */
export async function getMediaPreviewUrl(
  item: DeviceMediaItem,
  maxSize: number = 1280
): Promise<string | null> {
  if (Capacitor.isNativePlatform() && item.uri && item.uri.startsWith('content://')) {
    try {
      const res = await NativeDeviceMedia.getMediaPreview({
        uri: item.uri,
        id: item.id,
        type: item.type,
        size: item.size,
        orientation: item.orientation,
        maxSize,
      })
      return toRenderableThumbnailUrl(res?.thumbnail) ?? item.thumbnail ?? null
    } catch (err) {
      console.warn('Native getMediaPreview failed:', err)
      return item.thumbnail ?? null
    }
  }
  return item.uri || item.thumbnail || null
}

// ─── Trip Media Management (IndexedDB) ──────────────────────────────────────────

export async function getTripMediaItems(tripId: string): Promise<import('@/lib/db/schema').MediaItem[]> {
  const { getDb } = await import('@/lib/db')
  const db = await getDb()
  const all = await db.getAllFromIndex('mediaItems', 'by_tripId', tripId)
  return all.filter((it) => it.availabilityStatus !== 'unavailable')
}

export async function addMediaToTrip(
  tripId: string,
  items: Array<{
    filename: string
    mimeType: string
    mediaType: 'photo' | 'video'
    sizeBytes: number
    capturedAt: string
    storageUri: string
    thumbnailUri?: string | null
    durationSeconds?: number | null
  }>
): Promise<import('@/lib/db/schema').MediaItem[]> {
  const { getDb } = await import('@/lib/db')
  const { newId, now } = await import('@/lib/db/schema')
  const db = await getDb()

  const created: import('@/lib/db/schema').MediaItem[] = []
  const tx = db.transaction('mediaItems', 'readwrite')

  for (const item of items) {
    const record: import('@/lib/db/schema').MediaItem = {
      id: newId(),
      tripId,
      filename: item.filename,
      mimeType: item.mimeType,
      mediaType: item.mediaType,
      sizeBytes: item.sizeBytes,
      capturedAt: item.capturedAt,
      contentHash: null,
      localStorageReference: item.storageUri,
      thumbnailUri: item.thumbnailUri ?? null,
      durationSeconds: item.durationSeconds ?? null,
      sourceDeviceId: null,
      availabilityStatus: 'local',
      createdAt: now(),
    }
    await tx.objectStore('mediaItems').put(record)
    created.push(record)
  }

  await tx.done
  return created
}

export async function removeMediaItem(id: string): Promise<void> {
  const { getDb } = await import('@/lib/db')
  const db = await getDb()
  await db.delete('mediaItems', id)
}

export async function setTripCoverMedia(tripId: string, mediaId: string | null): Promise<void> {
  const { getDb } = await import('@/lib/db')
  const { now } = await import('@/lib/db/schema')
  const db = await getDb()
  const trip = await db.get('trips', tripId)
  if (!trip) return
  await db.put('trips', { ...trip, coverMediaId: mediaId, updatedAt: now() })
}

