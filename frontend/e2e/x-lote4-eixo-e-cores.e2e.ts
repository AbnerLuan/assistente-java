import { expect, test, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi, type TemaDoCliente } from './api';
import { exemplo } from './dados/exemplos';

async function abrir(page: Page, tema: TemaDoCliente, largura: number, dias: number) {
  await page.setViewportSize({ width: largura, height: 844 });
  simularApi(page, { painel: 'equipe', tema, mensagens: 45 });
  await page.route('**/api/atendimento/indicadores?*', (rota) => {
    const base = exemplo('/api/atendimento/indicadores', new URL(rota.request().url()).searchParams) as Record<string, any>;
    const hoje = Date.now();
    const por_dia = Array.from({ length: dias }, (_, i) => ({ dia: new Date(hoje - (dias - 1 - i) * 86_400_000).toISOString().slice(0, 10), conversas: 6, respondidas_ia: 4, respondidas_colaborador: 1 }));
    return rota.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ ...base, periodo: { ...base['periodo'], dias }, por_dia }) });
  });
  await entrarComoSessao(page, tema);
  await page.goto('/admin/atendimento/indicadores');
  await page.waitForLoadState('networkidle');
}

// D12: o eixo do gráfico não se sobrepõe a 390 px ("dd/mm" só quando cabe; senão "dd")
for (const dias of [7, 10, 12, 14]) {
  test(`eixo sem encostar 390px ${dias} dias`, async ({ page }) => {
    await abrir(page, 'deu-retorno', 390, dias);
    const caixas = await page.locator('[data-eixo] li').evaluateAll((els) => els.map((e) => {
      const r = document.createRange(); r.selectNodeContents(e); const b = r.getBoundingClientRect(); return { x: b.x, w: b.width, t: e.textContent };
    }));
    for (let i = 1; i < caixas.length; i++) {
      const folga = caixas[i].x - (caixas[i - 1].x + caixas[i - 1].w);
      expect(folga, `${caixas[i - 1].t} / ${caixas[i].t}`).toBeGreaterThanOrEqual(2);
    }
  });
}

// D13: a cor segue o significado em todos os temas: "Sem resposta" na cor de erro do tema e "Pela equipe" na de informação, nunca a de erro
for (const tema of ['deu-retorno', 'deu-retorno-escuro', 'otimiza'] as TemaDoCliente[]) {
  test(`cores pelo significado ${tema}`, async ({ page }) => {
    await abrir(page, tema, 1920, 7);
    const c = await page.evaluate(() => {
      const resolver = (variavel: string) => {
        const sonda = document.createElement('i');
        sonda.style.backgroundColor = `var(${variavel})`;
        document.body.appendChild(sonda);
        const cor = getComputedStyle(sonda).backgroundColor;
        sonda.remove();
        return cor;
      };
      const cor = (s: string) => getComputedStyle(document.querySelector(s)!).backgroundColor;
      return {
        ia: cor('.serie__parte--1'),
        equipe: cor('.serie__parte--2'),
        sem: cor('.serie__parte--3'),
        erro: resolver('--otz-color-feedback-error-border'),
        info: resolver('--otz-color-feedback-info-border'),
      };
    });
    expect(c.sem).toBe(c.erro);
    expect(c.equipe).toBe(c.info);
    expect(c.equipe).not.toBe(c.erro);
    expect(c.ia).not.toBe(c.equipe);
    expect(c.ia).not.toBe(c.sem);
  });
}
