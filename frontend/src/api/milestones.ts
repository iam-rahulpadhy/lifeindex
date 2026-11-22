import apiClient from './apiClient';

export type MilestoneStatus =
  | 'ACTIVE'
  | 'COMPLETED'
  | 'MISSED'
  | 'EXCUSED'
  | 'CANCELLED';

export interface Milestone {
  id: string;
  title: string;
  targetDate: string;
  isCompleted: boolean;
  status: MilestoneStatus;
  completedAt?: string | null;
  excuseNote?: string | null;
  excusedAt?: string | null;
  cancelledAt?: string | null;
  dueAtUtc?: string | null;
  settledAt?: string | null;
  appliedEventId?: string | null;
  appliedPercent?: number | null;
  locked: boolean;
  createdAt: string;
}

export interface MilestoneRequest {
  title: string;
  targetDate: string;
  isCompleted: boolean;
}

export const getMilestones = async (): Promise<Milestone[]> => {
  const response = await apiClient.get('/milestones');
  return response.data;
};

export const createMilestone = async (data: MilestoneRequest): Promise<Milestone> => {
  const response = await apiClient.post('/milestones', data);
  return response.data;
};

export const updateMilestone = async (id: string, data: MilestoneRequest): Promise<Milestone> => {
  const response = await apiClient.put(`/milestones/${id}`, data);
  return response.data;
};

export const excuseMilestone = async (id: string, reason?: string): Promise<Milestone> => {
  const response = await apiClient.post(`/milestones/${id}/excuse`, reason ? { reason } : {});
  return response.data;
};

export const cancelMilestone = async (id: string): Promise<Milestone> => {
  const response = await apiClient.post(`/milestones/${id}/cancel`);
  return response.data;
};

export const deleteMilestone = async (id: string): Promise<void> => {
  await apiClient.delete(`/milestones/${id}`);
};
