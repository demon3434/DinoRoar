export interface PromotionTarget {
  id?: number
  promotion_id?: number
  target_scope?: 'ALL' | 'ITEM_TYPE' | 'COLLECTION' | 'SERIES' | 'SHOP_ITEM' | string
  target_type: 'ALL' | 'STICKER' | 'CANVAS_SET' | string
  target_id?: number | null
  target_name?: string
  discount_rate?: number
  fixed_price?: number
  special_price?: number
}

export interface PromotionItem {
  id: number
  name: string
  description?: string
  banner_url?: string
  start_time: string
  end_time: string
  is_active: boolean
  sort_order: number
  targets?: PromotionTarget[]
  rules?: any[]
  created_at?: string
  status?: 'ACTIVE' | 'UPCOMING' | 'EXPIRED' | 'DISABLED'
}
