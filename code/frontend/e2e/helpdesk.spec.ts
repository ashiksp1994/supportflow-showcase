import { expect, test } from '@playwright/test'
import { readCredentials, signIn, signOut, unique } from './helpers'

test('a new client opens a ticket, an agent replies, the client sees the answer', async ({ page }) => {
  const id = unique()
  const subject = `Printer jam ${id}`

  // Ticket admin adds the client.
  await signIn(page, 'ticket-admin')
  await page.getByLabel('Name', { exact: true }).fill(`Chris ${id}`)
  await page.getByLabel(/Email/).fill(`chris-${id}@example.test`)
  await page.getByRole('button', { name: 'Add and generate password' }).click()
  const client = await readCredentials(page)
  await signOut(page)

  // First sign-in: the one-time password must be replaced.
  await signIn(page, client.username, client.password)
  await page.getByLabel('New password').fill('client-password-123')
  await page.getByLabel('Repeat it').fill('client-password-123')
  await page.getByRole('button', { name: 'Save and continue' }).click()
  await expect(page.getByRole('heading', { level: 1, name: 'My tickets' })).toBeVisible()
  await page.getByLabel('Subject').fill(subject)
  await page.getByLabel("What's going on?").fill('The printer on floor 2 jams on every page.')
  await page.getByRole('button', { name: 'Submit ticket' }).click()
  await expect(page.getByRole('heading', { level: 1, name: subject })).toBeVisible()
  await signOut(page)

  // The agent finds it in the queue and replies.
  await signIn(page, 'agent')
  await page.getByRole('link', { name: subject }).click()
  await page.getByLabel('Reply').fill('Thanks Chris, a technician is on the way.')
  await page.getByRole('button', { name: 'Send reply' }).click()
  await expect(page.getByText('a technician is on the way')).toBeVisible()
  await expect(page.getByText('Open', { exact: true }).first()).toBeVisible() // first staff reply: NEW → OPEN
  await signOut(page)

  // The client sees the reply.
  await signIn(page, client.username, 'client-password-123')
  await page.getByRole('link', { name: subject }).click()
  await expect(page.getByText('a technician is on the way')).toBeVisible()
})
