import { useContext } from 'react'

import { AuthContext } from './authContext'

// Dostęp do stanu logowania w dowolnym komponencie
export function useAuth() {
    const value = useContext(AuthContext)
    if (!value) throw new Error('useAuth musi być użyty wewnątrz <AuthProvider>')
    return value
}
