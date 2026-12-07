import type { Page } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { join } from 'node:path';

// Capturas de tela do roteiro: só quando CAPTURAS aponta para uma pasta (ex.: CAPTURAS=C:/Temp/wtx12-shots/antes npm run e2e). Fora do repositório.
export async function capturar(pagina: Page, nome: string): Promise<void> {
  const pasta = process.env['CAPTURAS'];
  if (!pasta) return;
  mkdirSync(pasta, { recursive: true });
  await pagina.screenshot({ path: join(pasta, `${nome.replace(/[^\w.-]+/g, '_')}.png`) });
}
