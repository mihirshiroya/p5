import { Navigate, Route, Routes } from 'react-router-dom'
import { Access } from './Access'

export function App() {
  return <Routes>
    <Route path="/login" element={<Access><h1>Sign in</h1></Access>} />
    <Route path="*" element={<Navigate replace to="/login" />} />
  </Routes>
}
