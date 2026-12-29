export type UserType = 'ADMIN' | 'USER' | 'BLOCKED' | 'AWAITING_ACCESS'
export type User = {
  logged_in: boolean
  id: string
  name: string
  display_name: string
  color: string
  profile_picture: string
  auth_type: string
  auth_types: string[]
  local_auth_enabled: boolean
  registration_enabled: boolean
  password_reset_enabled: boolean
  email?: string
  type: UserType
  time_zone?: string | null
}
export type PublicUser = {
  id: string
  name: string
  display_name: string
  avatar: string
}

export type LoginModalMode = 'login' | 'register' | 'forgot' | 'forgot-code' | 'forgot-password'
