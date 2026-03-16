import { HeroSection } from './components/HeroSection'
import { FeatureSection } from './components/FeatureSection'
import { HowItWorksSection } from './components/HowItWorksSection'
import { DownloadSection } from './components/DownloadSection'
import { Footer } from './components/Footer'
import './App.css'

function App() {
  return (
    <>
      <HeroSection />
      <FeatureSection />
      <HowItWorksSection />
      <DownloadSection />
      <Footer />
    </>
  )
}

export default App
