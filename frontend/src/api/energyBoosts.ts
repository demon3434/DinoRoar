import apiClient from '@/api/client'
import type {
  EnergyBoostItem,
  EnergyBoostListParams,
  EnergyBoostPaginationResponse,
  EnergyBoostPayload
} from '@/types/energyBoost'

export function fetchEnergyBoosts(params: EnergyBoostListParams): Promise<EnergyBoostPaginationResponse> {
  return apiClient.get('/api/admin/energy-boosts', { params }) as Promise<EnergyBoostPaginationResponse>
}

export function createEnergyBoost(payload: EnergyBoostPayload): Promise<EnergyBoostItem> {
  return apiClient.post('/api/admin/energy-boosts', payload) as Promise<EnergyBoostItem>
}

export function updateEnergyBoost(id: number, payload: Partial<EnergyBoostPayload>): Promise<EnergyBoostItem> {
  return apiClient.put(`/api/admin/energy-boosts/${id}`, payload) as Promise<EnergyBoostItem>
}

export function toggleEnergyBoostActive(id: number, isActive: boolean): Promise<EnergyBoostItem> {
  return apiClient.patch(`/api/admin/energy-boosts/${id}/toggle-active`, {
    is_active: isActive
  }) as Promise<EnergyBoostItem>
}

export function deleteEnergyBoost(id: number): Promise<{ success: boolean; message: string }> {
  return apiClient.delete(`/api/admin/energy-boosts/${id}`) as Promise<{ success: boolean; message: string }>
}

