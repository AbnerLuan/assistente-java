// Spec vistoria X1: na conversa aberta do painel do cliente só a lista de mensagens rola. Navegador real, API simulada (e2e/api.ts).
import { expect, test, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi, type TemaDoCliente } from './api';
import { capturar } from './capturas';

const TAMANHOS = [
  { nome: '1920x889', largura: 1920, altura: 889 },
  { nome: '1366x768', largura: 1366, altura: 768 },
  { nome: '390x844', largura: 390, altura: 844 },
];
const TEMAS: { nome: string; id: TemaDoCliente }[] = [
  { nome: 'claro', id: 'deu-retorno' },
  { nome: 'escuro', id: 'deu-retorno-escuro' },
  { nome: 'verde', id: 'otimiza' },
];

async function abrirConversa(pagina: Page, tema: TemaDoCliente, tamanho: { largura: number; altura: number }, opcoes: { anteriores?: number } = {}): Promise<void> {
  await pagina.setViewportSize({ width: tamanho.largura, height: tamanho.altura });
  simularApi(pagina, { painel: 'cliente', tema, mensagens: 45, anteriores: opcoes.anteriores });
  await entrarComoSessao(pagina);
  await pagina.goto('/admin/cliente/conversas/1');
  await expect(pagina.locator('[data-mensagens] > li')).toHaveCount(45);
  await expect(pagina.locator('html')).toHaveAttribute('data-tema', tema);
  // O chat abre na última mensagem; espera a posição assentar
  await pagina.waitForTimeout(300);
}

const posicao = (pagina: Page, seletor: string) =>
  pagina.locator(seletor).first().evaluate((e) => {
    const r = e.getBoundingClientRect();
    return { topo: Math.round(r.top * 10) / 10, esquerda: Math.round(r.left * 10) / 10 };
  });

test.describe('CAX1.1: o conteúdo da página não rola com a conversa aberta', () => {
  for (const tamanho of TAMANHOS) {
    for (const tema of TEMAS) {
      test(`${tamanho.nome}, tema ${tema.nome}`, async ({ page }) => {
        await abrirConversa(page, tema.id, tamanho);
        await capturar(page, `conversa-${tamanho.nome}-${tema.nome}`);
        const medidas = await page.locator('main.cliente-conteudo').evaluate((m) => ({ rolagem: m.scrollHeight, altura: m.clientHeight }));
        expect(medidas.rolagem, 'main.scrollHeight == main.clientHeight').toBe(medidas.altura);
        // E só a lista de mensagens rola de fato
        const lista = await page.locator('[data-rolagem]').evaluate((l) => ({ rolagem: l.scrollHeight, altura: l.clientHeight }));
        expect(lista.rolagem).toBeGreaterThan(lista.altura);
      });
    }
  }
});

test.describe('CAX1.2: a roda do mouse sobre a lista não move o cabeçalho nem o campo de resposta', () => {
  for (const tamanho of TAMANHOS) {
    test(tamanho.nome, async ({ page }) => {
      await abrirConversa(page, 'deu-retorno', tamanho);
      const lista = page.locator('[data-rolagem]');
      const centro = await lista.boundingBox();
      expect(centro).not.toBeNull();
      await page.mouse.move(centro!.x + centro!.width / 2, centro!.y + centro!.height / 2);

      for (const extremo of ['fim', 'topo'] as const) {
        await lista.evaluate((l, onde) => {
          l.scrollTop = onde === 'fim' ? l.scrollHeight : 0;
        }, extremo);
        await page.waitForTimeout(100);
        const antes = { topo: await posicao(page, '[data-contato]'), campo: await posicao(page, '#cliente-resposta'), main: await page.locator('main.cliente-conteudo').evaluate((m) => m.scrollTop) };
        // Roda para além do limite: para baixo no fim, para cima no topo (a rolagem sobraria para o pai)
        await page.mouse.wheel(0, extremo === 'fim' ? 600 : -600);
        await page.waitForTimeout(250);
        const depois = { topo: await posicao(page, '[data-contato]'), campo: await posicao(page, '#cliente-resposta'), main: await page.locator('main.cliente-conteudo').evaluate((m) => m.scrollTop) };
        expect(depois.topo, `cabeçalho (${extremo})`).toEqual(antes.topo);
        expect(depois.campo, `campo de resposta (${extremo})`).toEqual(antes.campo);
        expect(depois.main, `rolagem do main (${extremo})`).toBe(antes.main);
      }
    });
  }
});

test.describe('CAX1.3: "Ver mensagens anteriores" mantém a posição de leitura', () => {
  for (const tamanho of TAMANHOS) {
    test(tamanho.nome, async ({ page }) => {
      await abrirConversa(page, 'deu-retorno', tamanho, { anteriores: 30 });
      const lista = page.locator('[data-rolagem]');
      await lista.evaluate((l) => (l.scrollTop = 0));
      await page.waitForTimeout(100);
      // A primeira mensagem inteira visível na lista (guarda o elemento para achá-la de novo depois). Mede a bolha, não o item: o item leva o separador do dia, que some da
      // mensagem que deixa de abrir a lista quando as anteriores chegam
      const primeira = await lista.evaluateHandle((l) => {
        const area = l.getBoundingClientRect();
        return [...l.querySelectorAll('[data-mensagens] app-bolha-mensagem')].find((b) => b.getBoundingClientRect().top >= area.top) ?? null;
      });
      const topoAntes = await primeira.evaluate((li) => (li as HTMLElement).getBoundingClientRect().top);
      await page.locator('[data-anteriores]').click();
      await expect(page.locator('[data-mensagens] > li')).toHaveCount(75);
      await page.waitForTimeout(300);
      const topoDepois = await primeira.evaluate((li) => (li as HTMLElement).getBoundingClientRect().top);
      expect(Math.abs(topoDepois - topoAntes), `a mensagem foi de ${topoAntes} para ${topoDepois}`).toBeLessThanOrEqual(2);
    });
  }
});

// O main não rola na conversa (overflow: hidden): o que não coubesse seria cortado. Com "Opções da conversa" aberto e o aviso de "Esperando você" (a conversa 2 está com a equipe),
// o painel de opções encolhe (com rolagem própria) e o campo de resposta continua na tela, também numa tela baixa como a do celular com o teclado aberto (resizes-content).
test.describe('CAX1.5: com Opções e o aviso de espera abertos, o campo de resposta fica na tela', () => {
  const TELAS = [
    { nome: '390x844', largura: 390, altura: 844 },
    { nome: '390x500 (teclado aberto)', largura: 390, altura: 500 },
    { nome: '1366x768', largura: 1366, altura: 768 },
    { nome: '1366x500', largura: 1366, altura: 500 },
  ];
  for (const tela of TELAS) {
    test(tela.nome, async ({ page }) => {
      await page.setViewportSize({ width: tela.largura, height: tela.altura });
      simularApi(page, { painel: 'cliente', tema: 'deu-retorno', mensagens: 45 });
      await entrarComoSessao(page);
      await page.goto('/admin/cliente/conversas/2');
      await expect(page.locator('[data-mensagens] > li')).toHaveCount(45);
      // Em tela baixa (teclado aberto) o aviso sai e a etiqueta do cabeçalho segue dizendo que a conversa espera a equipe
      if (tela.altura > 576) await expect(page.locator('[data-espera]')).toBeVisible();
      else await expect(page.locator('.conversa-chat__topo [data-situacao]')).toContainText('Esperando você');
      await page.locator('[data-opcoes]').click();
      await expect(page.locator('[data-opcoes-painel]')).toBeVisible();
      await page.waitForTimeout(300);
      await capturar(page, `conversa-opcoes-${tela.nome.split(' ')[0]}`);
      const campo = await page.locator('#cliente-resposta').evaluate((e) => {
        const r = e.getBoundingClientRect();
        return { y: r.top, height: r.height };
      });
      expect(campo.y, 'topo do campo dentro da tela').toBeGreaterThanOrEqual(0);
      expect(campo.y + campo.height, 'fim do campo dentro da tela').toBeLessThanOrEqual(tela.altura);
      const main = await page.locator('main.cliente-conteudo').evaluate((m) => ({ rolagem: m.scrollHeight, altura: m.clientHeight }));
      expect(main.rolagem, 'main.scrollHeight == clientHeight').toBe(main.altura);
      // O campo não fica sob a barra de baixo do celular
      const barra = page.locator('nav[data-menu="barra"]');
      if (await barra.count()) {
        const topoDaBarra = await barra.evaluate((n) => n.getBoundingClientRect().top);
        expect(campo.y + campo.height, 'campo acima da barra de baixo').toBeLessThanOrEqual(topoDaBarra + 1);
      }
    });
  }
});
