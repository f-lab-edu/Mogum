import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiFetch } from './client'
import { courseKey, coursesKey, roadmapKey, roadmapsKey } from './queryKeys'
import type { CourseResponse } from './useCourse'

type RoadmapStatus = 'REVIEWING' | 'IN_PROGRESS' | 'COMPLETED' | (string & Record<never, never>)

export interface RoadmapResponse {
  id: number
  title: string
  description: string
  status: RoadmapStatus
  courses: {
    id: number
    position: number
    title: string
    description: string
    concepts: { name: string; definition: string }[]
    status: CourseResponse['status']
    progress: 'NOT_PLANNED' | 'GENERATING' | 'FAILED' | 'GENERATED' | (string & Record<never, never>)
    jobId?: number
  }[]
  nextCourse?: { courseId: number; enabled: boolean }
}

export interface RoadmapsResponse {
  roadmaps: {
    id: number
    title: string
    description: string
    status: RoadmapStatus
    completedCourses: number
    totalCourses: number
  }[]
}

export function readRoadmap(roadmapId: string, signal?: AbortSignal) {
  return apiFetch<RoadmapResponse>(`/roadmaps/${encodeURIComponent(roadmapId)}`, { signal })
}

export function readRoadmaps(signal?: AbortSignal) {
  return apiFetch<RoadmapsResponse>('/roadmaps', { signal })
}

export function useRoadmap(roadmapId: string) {
  return useQuery({
    queryKey: roadmapKey(roadmapId),
    queryFn: ({ signal }) => readRoadmap(roadmapId, signal),
    enabled: roadmapId.length > 0,
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  })
}

export function useRoadmaps() {
  return useQuery({
    queryKey: roadmapsKey,
    queryFn: ({ signal }) => readRoadmaps(signal),
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  })
}

export function useRoadmapDeletion(roadmapId: string) {
  const client = useQueryClient()
  return useMutation<void, Error, number[]>({
    mutationFn: () => apiFetch<void>(`/roadmaps/${encodeURIComponent(roadmapId)}`, { method: 'DELETE' }),
    retry: false,
    onSuccess: async (_result, courseIds) => {
      await client.cancelQueries({ queryKey: roadmapKey(roadmapId), exact: true })
      await client.cancelQueries({ queryKey: roadmapsKey, exact: true })
      await client.cancelQueries({ queryKey: coursesKey, exact: true })
      await client.cancelQueries({ queryKey: ['home'] })
      for (const courseId of courseIds) {
        await client.cancelQueries({ queryKey: courseKey(String(courseId)), exact: true })
      }
      const cache = client.getQueryCache()
      for (const queryKey of [roadmapKey(roadmapId), ...courseIds.map((id) => courseKey(String(id)))]) {
        const filters = { queryKey, exact: true }
        const detail = cache.find(filters)
        if (detail && detail.getObserversCount() > 0) {
          // 이동이 렌더되기 전에는 상세를 유지해 관찰자의 재조회를 막는다.
          const unsubscribe = cache.subscribe((event) => {
            if (event.query !== detail) return
            if (event.type === 'removed') unsubscribe()
            else if (event.type === 'observerRemoved' && detail.getObserversCount() === 0) {
              unsubscribe()
              client.removeQueries(filters)
            }
          })
        } else client.removeQueries(filters)
      }
      await client.invalidateQueries({ queryKey: roadmapsKey, exact: true, refetchType: 'none' })
      await client.invalidateQueries({ queryKey: coursesKey, exact: true, refetchType: 'none' })
      await client.invalidateQueries({ queryKey: ['home'], refetchType: 'none' })
    },
  })
}
