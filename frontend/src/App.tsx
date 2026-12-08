import { BrowserRouter, Route, Routes } from 'react-router'
import LandingPage from './pages/public/LandingPage'

export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<LandingPage />} />
      </Routes>
    </BrowserRouter>
  )
}
