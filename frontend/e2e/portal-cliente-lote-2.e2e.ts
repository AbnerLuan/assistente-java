// Spec UXC2: o padrão visual do portal do cliente em navegador real (API simulada, dados fictícios). Fontes e escala calculadas, cartões, campos, cor do que está ligado, "Voltar",
// destrutivo, espaços, larguras, alvos de toque, rolagem e foco; e o painel adm sem mudança. Capturas quando CAPTURAS aponta para uma pasta.
import { expect, test, type Locator, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi, type Cenario, type TemaDoCliente } from './api';
import { capturar } from './capturas';

const TELAS = [
  '/cliente', '/cliente/indicadores', '/cliente/conversas', '/cliente/conversas/1', '/cliente/esperando', '/cliente/relatorios', '/cliente/relatorios/1', '/cliente/configurar',
  '/cliente/agenda', '/cliente/agenda/faltas', '/cliente/agenda/espera', '/cliente/agenda/configurar', '/cliente/envio-em-massa', '/cliente/envio-em-massa/novo',
  '/cliente/envio-em-massa/1', '/cliente/numeros-ignorados', '/cliente/whatsapp', '/cliente/equipe', '/cliente/plano', '/cliente/ajuda', '/cliente/conta',
];
const TEMAS: TemaDoCliente[] = ['deu-retorno', 'deu-retorno-escuro', 'otimiza'];

async function abrir(page: Page, caminho: string, largura = 1440, cenario: Partial<Cenario> = {}): Promise<void> {
  await page.setViewportSize({ width: largura, height: largura < 700 ? 844 : 900 });
  simularApi(page, { painel: 'cliente', tema: 'deu-retorno', ...cenario });
  await entrarComoSessao(page, undefined, cenario.verComo && caminho !== '/cliente');
  await page.goto(`/admin${caminho}`);
  await page.waitForLoadState('networkidle');
  await expect(page.locator('main h1, .cliente-topo, h1').first()).toBeVisible();
}

const estilo = (alvo: Locator, propriedade: string) => alvo.first().evaluate((e, p) => getComputedStyle(e).getPropertyValue(p), propriedade);
const fonte = async (alvo: Locator) => (await estilo(alvo, 'font-family')).split(',')[0].replace(/["']/g, '');
const caixa = async (alvo: Locator) => (await alvo.first().boundingBox())!;
const noPortal = (page: Page) => page.evaluate(() => document.documentElement.hasAttribute('data-portal'));
// A cor que um token vale na página, já como rgb()
const cor = (page: Page, token: string) =>
  page.evaluate((t) => {
    const e = document.body.appendChild(document.createElement('i'));
    e.style.color = `var(${t})`;
    const c = getComputedStyle(e).color;
    e.remove();
    return c;
  }, token);

test('CAUXC2.1 e .3: Sora no título, Inter no texto e a escala 28/18/16/14, inclusive no diálogo da Agenda', async ({ page }) => {
  await abrir(page, '/cliente');
  const titulo = page.locator('main h1');
  expect(await fonte(titulo)).toBe('Sora');
  expect(await estilo(titulo, 'font-size')).toBe('28px');
  expect(await estilo(page.locator('main h2'), 'font-size')).toBe('18px');
  expect(await fonte(page.locator('main h2'))).toBe('Sora');
  expect(await fonte(page.locator('body'))).toBe('Inter');
  expect(await estilo(page.locator('body'), 'font-size')).toBe('16px');
  expect(await estilo(page.locator('.cliente-rodape'), 'font-size')).toBe('14px');
  // A fonte carrega mesmo (não é só o nome no CSS)
  expect(await page.evaluate(async () => (await document.fonts.load('700 28px Sora')).length && (await document.fonts.load('400 16px Inter')).length)).toBeGreaterThan(0);

  await abrir(page, '/cliente/agenda');
  await page.locator('[data-marcar]').first().click();
  const dialogo = page.locator('dialog[open]');
  await expect(dialogo).toBeVisible();
  await capturar(page, 'uxc2-dialogo-marcar');
  expect(await fonte(dialogo.locator('h2'))).toBe('Sora');
  expect(await fonte(dialogo.locator('select.otz-campo__controle'))).toBe('Inter');
});

for (const [nome, caminho] of [['conversa', '/cliente/conversas/1'], ['relatorio', '/cliente/relatorios/1']] as const)
  test(`CAUXC2.3 ${nome}: o título usa a mesma escala (28 px)`, async ({ page }) => {
    for (const largura of [1440, 390]) {
      await abrir(page, caminho, largura);
      expect(await estilo(page.locator('main h1'), 'font-size')).toBe('28px');
      expect(await fonte(page.locator('main h1'))).toBe('Sora');
    }
  });

test('CAUXC2.2: o painel adm continua em Exo 2 e Nunito e não tem o atributo', async ({ page }) => {
  simularApi(page, { painel: 'equipe', tema: 'deu-retorno' });
  await entrarComoSessao(page);
  await page.goto('/admin/atendimento/envios');
  await page.waitForLoadState('networkidle');
  expect(await noPortal(page)).toBe(false);
  expect(await fonte(page.locator('h1'))).toBe('Exo 2');
  expect(await estilo(page.locator('h1'), 'font-size')).toBe('32px');
  expect(await fonte(page.locator('body'))).toBe('Nunito');
});

test('CAUXC2.2: sair do "Ver como" pelas telas da equipe tira o padrão do portal', async ({ page }) => {
  await abrir(page, '/cliente', 1440, { verComo: true });
  expect(await noPortal(page)).toBe(true);
  expect(await fonte(page.locator('main h1'))).toBe('Sora');
  await page.locator('[data-telas-da-equipe]').click();
  await expect(page.locator('.cliente-topo')).toHaveCount(0);
  await expect.poll(() => noPortal(page)).toBe(false);
  expect(await fonte(page.locator('body'))).toBe('Nunito');
  expect(await fonte(page.locator('h1').first())).toBe('Exo 2');
});

test('CAUXC2.2: sair da conta tira o atributo (o login não é o portal)', async ({ page }) => {
  await abrir(page, '/cliente');
  await page.locator('[data-pessoa]').click();
  await page.locator('[data-pessoa-item="sair"]').click();
  await expect(page).toHaveURL(/\/login/);
  expect(await noPortal(page)).toBe(false);
});

test('CAUXC2.4: cartões e itens sem sombra, com borda fina; sombra só no que flutua; sem cartão dentro de cartão', async ({ page }) => {
  for (const caminho of ['/cliente', '/cliente/conversas', '/cliente/esperando', '/cliente/agenda/configurar', '/cliente/relatorios', '/cliente/envio-em-massa/novo']) {
    await abrir(page, caminho);
    const cartoes = page.locator('main :is(.otz-card, .cliente-linha, .conversas-linha, .agenda-item)');
    await expect(cartoes.first()).toBeVisible();
    const medidas = await cartoes.evaluateAll((es) =>
      es.map((e) => {
        const s = getComputedStyle(e);
        return { sombra: s.boxShadow, borda: s.borderTopWidth, dentro: !!e.parentElement?.closest('.otz-card'), lados: s.borderLeftWidth };
      }),
    );
    expect(medidas.filter((m) => m.sombra !== 'none'), caminho).toEqual([]);
    expect(medidas.filter((m) => !m.dentro && m.borda !== '1px'), caminho).toEqual([]);
    // Dentro de um cartão o item é uma linha com divisória, não outra caixa (os cartões de escolha continuam com borda)
    expect(await page.locator('main .otz-card :is(.otz-card, .agenda-item, li.cliente-linha)').evaluateAll((es) => es.filter((e) => getComputedStyle(e).borderLeftWidth !== '0px').length), caminho).toBe(0);
    expect(await estilo(page.locator('.cliente-topo'), 'box-shadow'), caminho).toBe('none');
  }
  await abrir(page, '/cliente', 390);
  expect(await estilo(page.locator('.cliente-barra'), 'box-shadow')).not.toBe('none');
});

test('CAUXC2.11: o link que é cartão continua com o texto à esquerda no celular', async ({ page }) => {
  for (const [caminho, cartao] of [['/cliente/esperando', 'a.cliente-linha'], ['/cliente/relatorios', 'a.relatorios-item']] as const) {
    await abrir(page, caminho, 390);
    const recuos = await page.locator(cartao).first().evaluate((a) => [...a.children].map((f) => Math.round(f.getBoundingClientRect().x - a.getBoundingClientRect().x)));
    expect(new Set(recuos).size, `${caminho} ${recuos}`).toBe(1);
  }
});

const CAMPOS = 'main input:not([type="checkbox"], [type="radio"], [type="file"]), main select';
for (const caminho of ['/cliente', '/cliente/relatorios', '/cliente/configurar', '/cliente/agenda', '/cliente/agenda/espera', '/cliente/envio-em-massa/novo', '/cliente/conta', '/cliente/indicadores'])
  test(`CAUXC2.5 ${caminho}: uma caixa de campo só (48 px, canto de 12 px, borda inteira)`, async ({ page }) => {
    await abrir(page, caminho);
    const campos = page.locator(CAMPOS).filter({ visible: true });
    await expect(campos.first()).toBeVisible();
    const fora = await campos.evaluateAll((es) =>
      es
        .map((e) => {
          const s = getComputedStyle(e);
          return `${Math.round(e.getBoundingClientRect().height)}/${s.borderRadius}/${s.borderTopWidth} ${s.borderRightWidth} ${s.borderBottomWidth} ${s.borderLeftWidth}`;
        })
        .filter((m) => m !== '48/12px/1px 1px 1px 1px'),
    );
    expect(fora).toEqual([]);
  });

for (const tema of TEMAS)
  test(`CAUXC2.6 ${tema}: o que está ligado usa a cor do texto, o número em destaque também e o menu atual segue no destaque`, async ({ page }) => {
    await abrir(page, '/cliente', 1440, { tema });
    const texto = await cor(page, '--otz-color-text-default');
    const ligado = page.locator('main .otz-segmentado__opcao[aria-pressed="true"]');
    expect(await estilo(ligado, 'background-color')).toBe(texto);
    expect(await estilo(ligado, 'color')).toBe(await cor(page, '--otz-color-bg-surface'));
    expect(await estilo(page.locator('.cliente-destaque__numero'), 'color')).toBe(texto);
    expect(await estilo(page.locator('.cliente-lateral .cliente-item--ativo'), 'background-color')).toBe(await cor(page, '--otz-color-bg-selected'));

    await abrir(page, '/cliente/agenda', 1440, { tema });
    for (const alvo of ['[data-visao][aria-pressed="true"]', '[data-grupo-opcao][aria-pressed="true"]']) expect(await estilo(page.locator(alvo), 'background-color'), alvo).toBe(texto);
    expect(await estilo(page.locator('.cal-grade__titulo--hoje'), 'background-color')).toBe(await cor(page, '--otz-color-bg-subtle'));
    // A ação principal da tela continua na cor de ação
    expect(await estilo(page.locator('[data-marcar]'), 'background-color')).toBe(await cor(page, '--otz-color-action-primary-bg'));

    await abrir(page, '/cliente/conversas', 1440, { tema });
    expect(await estilo(page.locator('.otz-chip-filtro[aria-pressed="true"]'), 'background-color')).toBe(texto);
  });

const VOLTAR = [
  ['/cliente/agenda/faltas', '/admin/cliente/agenda'],
  ['/cliente/agenda/espera', '/admin/cliente/agenda'],
  ['/cliente/relatorios/1', '/admin/cliente/relatorios'],
  ['/cliente/conversas/1', '/admin/cliente/conversas'],
  ['/cliente/indicadores', '/admin/cliente'],
  ['/cliente/envio-em-massa/novo', '/admin/cliente/envio-em-massa'],
  ['/cliente/envio-em-massa/1', '/admin/cliente/envio-em-massa'],
] as const;
for (const [caminho, destino] of VOLTAR)
  test(`CAUXC2.7 ${caminho}: "Voltar" é um link com seta acima do título`, async ({ page }) => {
    for (const largura of [1440, 390]) {
      await abrir(page, caminho, largura);
      const voltar = page.locator('main :is(a.cliente-voltar, a[data-voltar-portal])');
      await expect(voltar).toHaveCount(1);
      await expect(voltar).toHaveAttribute('href', destino);
      await expect(voltar.locator('.pi-arrow-left')).toHaveCount(1);
      expect(await estilo(voltar, 'background-color')).toBe('rgba(0, 0, 0, 0)');
      const [v, h] = [await caixa(voltar), await caixa(page.locator('main h1'))];
      expect(v.y + v.height).toBeLessThanOrEqual(h.y + 1);
      // No relatório, o botão de imprimir fica entre o link e a folha (o título é o da folha)
      if (!caminho.startsWith('/cliente/relatorios/')) expect(h.y - (v.y + v.height)).toBeLessThanOrEqual(24);
      await voltar.click();
      await expect(page).toHaveURL(new RegExp(`${destino}$`));
    }
  });

test('CAUXC2.8: fora do diálogo de confirmação o destrutivo é de contorno; dentro, vermelho cheio', async ({ page }) => {
  await abrir(page, '/cliente/agenda', 390);
  const cancelar = page.locator('main [data-lista] .otz-botao--perigo').first();
  expect(await estilo(cancelar, 'background-color')).toBe(await cor(page, '--otz-color-bg-surface'));
  expect(await estilo(cancelar, 'color')).toBe(await cor(page, '--otz-color-text-danger'));
  await cancelar.click();
  const confirmar = page.locator('dialog[open] [data-confirmar-cancelamento]');
  expect(await estilo(confirmar, 'background-color')).toBe(await cor(page, '--otz-color-action-danger-bg'));
});

test('CAUXC2.9: 8 px do rótulo ao campo, 16 entre campos e 32 entre seções, sem nada colado no cartão', async ({ page }) => {
  await abrir(page, '/cliente/agenda/espera');
  const vao = async (de: Locator, ate: Locator) => {
    const [a, b] = [await caixa(de), await caixa(ate)];
    return Math.round(b.y - (a.y + a.height));
  };
  expect(await vao(page.locator('label[for="esp-servico"]'), page.locator('#esp-servico'))).toBe(8);
  const [s, r] = [await caixa(page.locator('#esp-servico')), await caixa(page.locator('#esp-recurso'))];
  expect(Math.round(r.x - (s.x + s.width))).toBe(16);
  expect(await vao(page.locator('[data-cartao="recuperados"]'), page.locator('section[aria-labelledby="esp-incluir"]'))).toBe(32);
  expect(await vao(page.locator('main h1'), page.locator('[data-cartao="recuperados"]'))).toBeGreaterThanOrEqual(16);
  await abrir(page, '/cliente/relatorios/1');
  expect(await vao(page.locator('[data-acoes]'), page.locator('[data-folha]'))).toBeGreaterThanOrEqual(16);
  await abrir(page, '/cliente/agenda/configurar');
  expect(await vao(page.locator('main h1'), page.locator('main h1 + *'))).toBeGreaterThanOrEqual(16);
});

test('CAUXC2.9: no diálogo de marcar, "Dia" e "Outro horário" não ficam colados', async ({ page }) => {
  await abrir(page, '/cliente/agenda', 390);
  await page.locator('[data-marcar]').first().click();
  const dia = await caixa(page.locator('dialog[open] [data-campo="data"]'));
  const rotulo = await caixa(page.locator('dialog[open] label[for$="-hora"]'));
  expect(Math.round(rotulo.y - (dia.y + dia.height))).toBe(16);
});

test('CAUXC2.10: formulário até 720, leitura até 960, tabelas na coluna de 1.200 e o título no mesmo eixo', async ({ page }) => {
  await page.setViewportSize({ width: 1600, height: 900 });
  const largura = async (caminho: string, seletor: string) => {
    await abrir(page, caminho, 1600);
    return Math.round((await caixa(page.locator(seletor))).width);
  };
  const eixo: number[] = [];
  for (const [caminho, seletor, maximo] of [
    ['/cliente/configurar', 'main form', 720],
    ['/cliente/agenda/configurar', 'main app-configurar-agenda .otz-card', 720],
    ['/cliente/envio-em-massa/novo', 'main form.envios__form', 720],
    ['/cliente/conta', 'main .cliente-secao', 720],
    ['/cliente/ajuda', 'main app-ajuda-do-cliente > section', 960],
    ['/cliente/plano', 'main [data-uso]', 960],
  ] as const) {
    expect(await largura(caminho, seletor), caminho).toBe(maximo);
    eixo.push(Math.round((await caixa(page.locator('main h1'))).x));
  }
  expect(await largura('/cliente/agenda/faltas', 'main section[aria-labelledby="fal-servicos"]')).toBe(1200);
  eixo.push(Math.round((await caixa(page.locator('main h1'))).x));
  expect(new Set(eixo).size, eixo.join(' ')).toBe(1);
});

for (const caminho of TELAS)
  test(`CAUXC2.11 ${caminho}: nada que se toca tem menos de 44 px no celular`, async ({ page }) => {
    await abrir(page, caminho, 390);
    await page.waitForTimeout(200);
    const pequenos = await page.evaluate(() =>
      [...document.querySelectorAll<HTMLElement>('a[href], button, input:not([type="hidden"]), select, textarea, summary')]
        .filter((e) => !e.matches('.otz-pular') && !e.closest('.otz-sr-only') && getComputedStyle(e).visibility !== 'hidden')
        .map((e) => (e.matches('input[type="checkbox"], input[type="radio"]') ? (e.closest('label') ?? e) : e))
        .map((e) => ({ r: e.getBoundingClientRect(), e }))
        .filter(({ r }) => r.width > 1 && r.height > 1 && r.height < 43.5)
        .map(({ r, e }) => `${Math.round(r.height)} ${e.tagName} ${(e.textContent ?? '').trim().slice(0, 30)}`),
    );
    expect(pequenos).toEqual([]);
  });

for (const tema of TEMAS)
  for (const largura of [1440, 390])
    test(`CAUXC2.12 ${tema} ${largura}: sem rolagem horizontal e foco visível`, async ({ page }) => {
      for (const caminho of TELAS) {
        await abrir(page, caminho, largura, { tema });
        expect(
          await page.evaluate(() => {
            const main = document.querySelector('main')!;
            return Math.max(document.documentElement.scrollWidth - window.innerWidth, main.scrollWidth - main.clientWidth);
          }),
          caminho,
        ).toBeLessThanOrEqual(0);
        // Ordem de teclado: o primeiro Tab é o "Pular para o conteúdo"; os seguintes têm contorno de foco
        await page.keyboard.press('Tab');
        await expect(page.locator('[data-pular]')).toBeFocused();
        await page.locator('main').focus();
        for (let i = 0; i < 3; i++) {
          await page.keyboard.press('Tab');
          const contorno = await page.evaluate(() => {
            const a = document.activeElement as HTMLElement;
            if (!a || a === document.body) return 'solid';
            const alvo = a.closest<HTMLElement>('.configurar-opcao, .cliente-cor') ?? a;
            return getComputedStyle(alvo).outlineStyle;
          });
          expect(contorno, `${caminho} Tab ${i + 1}`).not.toBe('none');
        }
      }
    });

// ---------- Varreduras em todas as telas e abas (revisão) ----------
const DO_NUMERO = ['', '/conexao', '/quem-responde', '/limites', '/horario', '/equipe', '/contatos'].map((aba) => `/cliente/whatsapp/numero/1${aba}`);
const VER_COMO = ['/cliente/ia-avancada', ...DO_NUMERO];

// Abre cada tela (e, dentro dela, cada aba) e roda a medida; devolve os achados com o endereço e a aba
async function varrer(page: Page, medir: () => Promise<string[]>, largura = 1440, cenario: Partial<Cenario> = {}): Promise<string[]> {
  const achados: string[] = [];
  for (const caminho of [...TELAS, ...VER_COMO]) {
    await abrir(page, caminho, largura, { ...cenario, ...(VER_COMO.includes(caminho) ? { verComo: true } : {}) });
    await page.waitForTimeout(150);
    const abas = caminho.startsWith('/cliente/whatsapp/numero') ? 0 : await page.locator('main [role="tab"]').count();
    for (let i = 0; i < Math.max(abas, 1); i++) {
      if (abas) {
        await page.locator('main [role="tab"]').nth(i).click();
        await page.waitForTimeout(100);
      }
      for (const a of await medir()) achados.push(`${caminho}${abas ? ` aba ${i}` : ''}: ${a}`);
    }
  }
  return achados;
}

const descrever = `(e) => e.tagName.toLowerCase() + '.' + [...e.classList].join('.') + ' "' + (e.textContent ?? '').trim().replace(/\\s+/g, ' ').slice(0, 30) + '"'`;

test('CAUXC2.4 varredura: nenhum cartão nem indicador dentro de cartão, e nenhuma sombra parada', async ({ page }) => {
  test.setTimeout(120_000);
  const achados = await varrer(page, () =>
    page.evaluate((d) => {
      const desc = eval(d) as (e: Element) => string;
      return [...document.querySelectorAll<HTMLElement>('main :is(.otz-card, .otz-kpi)')]
        .filter((e) => e.getBoundingClientRect().width > 1)
        .filter((e) => {
          const s = getComputedStyle(e);
          return s.boxShadow !== 'none' || (!!e.parentElement?.closest('.otz-card') && (s.borderLeftWidth !== '0px' || s.borderRightWidth !== '0px'));
        })
        .map(desc);
    }, descrever),
  );
  expect(achados).toEqual([]);
});

test('CAUXC2.3 varredura: nenhuma etiqueta com menos de 14 px', async ({ page }) => {
  test.setTimeout(120_000);
  const achados = await varrer(page, () =>
    page.evaluate((d) => {
      const desc = eval(d) as (e: Element) => string;
      return [...document.querySelectorAll('main .otz-tag')].filter((e) => e.getBoundingClientRect().width > 1 && parseFloat(getComputedStyle(e).fontSize) < 14).map(desc);
    }, descrever),
  );
  expect(achados).toEqual([]);
});

for (const tema of ['deu-retorno', 'deu-retorno-escuro'] as const)
  test(`CAUXC2.6 varredura ${tema}: coral só na ação principal (uma por tela), no item do menu, nos links e na barra de uso do Plano`, async ({ page }) => {
    test.setTimeout(120_000);
    const achados = await varrer(
      page,
      () =>
        page.evaluate((d) => {
          const desc = eval(d) as (e: Element) => string;
          const CORAL = /rgb\((255, 90, 54|255, 112, 80|255, 130, 102|255, 122, 92|180, 50, 15|255, 233, 226)\)/;
          const principais = new Set<string>();
          const fora: string[] = [];
          for (const e of document.querySelectorAll<HTMLElement>('body *')) {
            const r = e.getBoundingClientRect();
            const s = getComputedStyle(e);
            if (r.width <= 1 || r.height <= 1 || s.visibility === 'hidden') continue;
            const texto = [...e.childNodes].some((n) => n.nodeType === 3 && n.textContent!.trim());
            const coral = CORAL.test(s.backgroundColor) || (texto && CORAL.test(s.color)) || (parseFloat(s.borderTopWidth) > 0 && CORAL.test(s.borderTopColor));
            if (!coral || e.closest('a[href]:not(.otz-botao), .cliente-link, .cliente-item--ativo, .cliente-barra, [data-uso], .cliente-previa__acao, .cliente-cor__amostra, [data-tema-previa]')) continue;
            const botao = e.closest<HTMLElement>('.otz-botao:not(.otz-botao--secundario, .otz-botao--perigo, .otz-botao--texto)');
            if (botao) principais.add((botao.textContent ?? '').trim());
            else fora.push(desc(e));
          }
          return principais.size > 1 ? [...fora, `mais de uma ação principal: ${[...principais].join(' | ')}`] : fora;
        }, descrever),
      1440,
      { tema },
    );
    expect(achados).toEqual([]);
  });

test('CAUXC2.9 varredura: 16 px entre o título do cartão e o que vem depois', async ({ page }) => {
  test.setTimeout(120_000);
  const achados = await varrer(page, () =>
    page.evaluate(() => {
      const fora: string[] = [];
      for (const t of document.querySelectorAll<HTMLElement>('main .otz-card > :is(h2, h3, .otz-secao__titulo, .otz-card__titulo, .otz-secao__cabecalho)')) {
        if (t.closest('.otz-kpi') || t.getBoundingClientRect().height <= 1) continue;
        let n = t.nextElementSibling as HTMLElement | null;
        // O primeiro irmão que se vê (componentes sem caixa própria entram pelo primeiro filho)
        while (n && getComputedStyle(n).display !== 'contents' && n.getBoundingClientRect().height <= 1) n = n.nextElementSibling as HTMLElement | null;
        if (!n) continue;
        const topos = [...(n.matches('fieldset') || n.getBoundingClientRect().height <= 1 ? n.querySelectorAll<HTMLElement>('*') : [n])]
          .map((e) => e.getBoundingClientRect())
          .filter((r) => r.width > 1 && r.height > 1)
          .map((r) => r.top);
        if (!topos.length) continue;
        const vao = Math.round(Math.min(...topos) - t.getBoundingClientRect().bottom);
        if (vao !== 16) fora.push(`${vao}px depois de "${(t.textContent ?? '').trim().slice(0, 30)}"`);
      }
      return fora;
    }),
  );
  expect(achados).toEqual([]);
});

const vao = async (de: Locator, ate: Locator) => {
  const [a, b] = [await caixa(de), await caixa(ate)];
  return Math.round(b.y - (a.y + a.height));
};

test('CAUXC2.9: título e subtítulo juntos, com 8 px', async ({ page }) => {
  for (const largura of [1440, 390])
    for (const caminho of ['/cliente/esperando', '/cliente/equipe', '/cliente/indicadores', '/cliente/envio-em-massa', '/cliente/envio-em-massa/novo', '/cliente/envio-em-massa/1']) {
      await abrir(page, caminho, largura);
      expect(await vao(page.locator('main h1'), page.locator('main h1 + p')), `${caminho} ${largura}`).toBe(8);
    }
});

test('CAUXC2.9: o erro não fica colado no título nem espremido ao lado do botão', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  simularApi(page, { painel: 'cliente', tema: 'deu-retorno' });
  await page.route('**/api/cliente/agenda**', (r) => r.fulfill({ status: 500, contentType: 'application/json', body: '{"detail":"Não foi possível carregar a agenda agora"}' }));
  await entrarComoSessao(page);
  await page.goto('/admin/cliente/agenda');
  const erro = page.locator('[data-erro="carga"]');
  await expect(erro).toBeVisible();
  expect(await vao(page.locator('main h1'), erro)).toBeGreaterThanOrEqual(16);
  expect((await caixa(erro.locator('span'))).width).toBeGreaterThanOrEqual(250);
});

test('CAUXC2.9: em uma linha só o seletor de período no celular e "Copiar a configuração" no computador', async ({ page }) => {
  const linhas = (alvo: Locator) =>
    alvo.evaluate((e) => {
      const r = document.createRange();
      r.selectNodeContents(e);
      return new Set([...r.getClientRects()].map((c) => Math.round(c.top))).size;
    });
  await abrir(page, '/cliente/indicadores', 390);
  for (const opcao of await page.locator('main .otz-segmentado__opcao').all()) expect(await linhas(opcao), await opcao.innerText()).toBe(1);
  await abrir(page, '/cliente/configurar', 1440);
  expect(await linhas(page.locator('[data-copiar-abrir]'))).toBe(1);
});

test('CAUXC2.7: número inválido no "Ver como" tem um só caminho de volta, o link do topo', async ({ page }) => {
  await abrir(page, '/cliente/whatsapp/numero/abc', 1440, { verComo: true });
  await expect(page.locator('main .otz-estado')).toBeVisible();
  await expect(page.locator('main a[href="/admin/cliente/whatsapp"]')).toHaveCount(1);
});

test('CAUXC2.6: a opção escolhida dos dados de cobrança não usa a cor de ação', async ({ page }) => {
  await abrir(page, '/cliente/conta');
  await page.locator('app-conta-do-cliente').getByRole('button', { name: 'Completar' }).click();
  const escolhida = page.locator('.dados-opcao--escolhida').first();
  await expect(escolhida).toBeVisible();
  expect(await estilo(escolhida, 'border-top-color')).toBe(await cor(page, '--otz-color-text-default'));
  expect(await estilo(escolhida, 'background-color')).toBe(await cor(page, '--otz-color-bg-subtle'));
});

test('CAUXC2.5 relatório: o valor médio usa o campo único', async ({ page }) => {
  await abrir(page, '/cliente/relatorios/1');
  const campo = page.locator('[data-campo-valor-medio]');
  expect(Math.round((await caixa(campo)).height)).toBe(48);
  for (const p of ['border-radius', 'border-top-width', 'border-left-width']) expect(await estilo(campo, p), p).toBe(p === 'border-radius' ? '12px' : '1px');
});

test('CAUXC2.7: na impressão saem o "Voltar", o topo e o menu do casco', async ({ page }) => {
  for (const largura of [1440, 390]) {
    await abrir(page, '/cliente/relatorios/1', largura);
    await page.emulateMedia({ media: 'print' });
    for (const seletor of ['main a.cliente-voltar', '.cliente-topo', '.cliente-lateral', '.cliente-barra', '.relatorio-acoes'])
      for (const alvo of await page.locator(seletor).all()) await expect(alvo, `${seletor} ${largura}`).toBeHidden();
    await expect(page.locator('[data-folha]')).toBeVisible();
    await page.emulateMedia({ media: 'screen' });
  }
});
