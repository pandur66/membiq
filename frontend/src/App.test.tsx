import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import App from './App'

test('renders the product heading', () => {
  render(<App />)
  expect(screen.getByRole('heading', { name: 'Membiq' })).toBeInTheDocument()
})
