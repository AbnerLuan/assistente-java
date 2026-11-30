// Spec O, O4 (CAO4.1): "Esperando a equipe (todos os clientes)", a fila única da equipe. API simulada (HttpTestingController); só dados sintéticos.
// Conferem-se: uma fila só somando os clientes, com o nome de cada um em cada linha; "Abrir" leva à conversa na ficha do cliente certo; só contagens e nomes de contato (nada de telefone,
// texto de mensagem ou identificador); a demonstração aparece como "Deu Retorno (demonstração)"; vazio, erro com "Tentar de novo" e aviso de cliente que não pôde ser lido; a atualização
// automática para ao sair da tela.
import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { bombear, el, limparBed, prepararBed, texto } from '../test/spec39';
import { EsperandoGeralPage } from './esperando-geral.page';
import { FilaGeral, INTERVALO_ESPERANDO_GERAL_MS } from './esperando-geral.service';

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed();
});
afterEach(() => limparBed());

const fila = (extra: Partial<FilaGeral> = {}): FilaGeral => ({
  total: 3,
  clientes: [
    { cliente_id: 2, nome: 'Cliente B', total: 2 },
    { cliente_id: 1, nome: 'Cliente da instalação', total: 1 },
  ],
  conversas: [
    { cliente_id: 1, cliente_nome: 'Cliente da instalação', conversa_id: 5, numero_id: 101, numero_apelido: 'Principal', nome: 'Caio da demo', desde: '2026-10-16T08:00:00' },
    { cliente_id: 2, cliente_nome: 'Cliente B', conversa_id: 21, numero_id: 201, numero_apelido: 'Recepção', nome: 'Bia da B', desde: '2026-10-16T13:00:00' },
    { cliente_id: 2, cliente_nome: 'Cliente B', conversa_id: 22, numero_id: 201, numero_apelido: 'Recepção', nome: null, desde: '2026-10-16T14:25:00' },
  ],
  clientes_com_falha: 0,
  ...extra,
});

async function abrir(resposta: FilaGeral | null = fila()) {
  const f = TestBed.createComponent(EsperandoGeralPage);
  f.detectChanges();
  const r = http.expectOne('/api/equipe/esperando');
  if (resposta) r.flush(resposta);
  await bombear(f);
  return { f, r };
}

describe('Esperando a equipe (todos os clientes)', () => {
  // CAU5.9.4: a tela diz que só conta passagens e que "sem resposta agora" é outro número
  it('a nota da definição diz que só conta passagens e cita a demonstração', async () => {
    const { f } = await abrir();
    const nota = texto(el(f).querySelector('[data-nota-definicao]'));
    expect(nota).toContain('passada para a equipe');
    expect(nota).toContain('Sem resposta agora');
    expect(nota).toContain('demonstração');
  });

  it('soma os clientes numa fila só, com o nome do cliente em cada linha, a espera maior primeiro', async () => {
    const { f } = await abrir();
    const linhas = Array.from(el(f).querySelectorAll('[data-conversa]'));
    expect(linhas.length).toBe(3);
    expect(texto(linhas[0].querySelector('[data-cliente-da-linha]'))).toBe('Deu Retorno (demonstração)');
    expect(texto(linhas[1].querySelector('[data-cliente-da-linha]'))).toBe('Cliente B');
    expect(texto(linhas[0])).toContain('Caio da demo');
    expect(texto(linhas[2])).toContain('Sem nome');
    expect(texto(el(f).querySelector('[data-total]'))).toBe('3');
    expect(texto(el(f).querySelector('[data-titulo]'))).toBe('Esperando a equipe (todos os clientes)');
  });

  it('cada linha abre a conversa na ficha do cliente certo, e a contagem por cliente leva à aba já filtrada', async () => {
    const { f } = await abrir();
    const abrirLinhas = Array.from(el(f).querySelectorAll<HTMLAnchorElement>('[data-acao="abrir"]')).map((a) => a.getAttribute('href'));
    expect(abrirLinhas).toEqual(['/equipe/clientes/1/conversas/5', '/equipe/clientes/2/conversas/21', '/equipe/clientes/2/conversas/22']);
    const chips = Array.from(el(f).querySelectorAll<HTMLAnchorElement>('[data-cliente-com-fila] a'));
    expect(chips.map((a) => texto(a))).toEqual(['Cliente B · 2', 'Deu Retorno (demonstração) · 1']);
    expect(chips[0].getAttribute('href')).toBe('/equipe/clientes/2/conversas?estado=aguardando');
    expect(el(f).querySelector('a[href^="/atendimento"]')).toBeNull();
  });

  it('só contagens e nomes de contato: nenhum telefone, texto de mensagem ou identificador na tela', async () => {
    const { f } = await abrir();
    const tela = texto(el(f));
    expect(tela).not.toMatch(/\d{10,}/);
    expect(tela).not.toContain('@');
    expect(tela.toLowerCase()).not.toContain('whatsapp.net');
  });

  it('fila vazia, erro com "Tentar de novo" e aviso de cliente que não pôde ser lido', async () => {
    const { f } = await abrir(fila({ total: 0, clientes: [], conversas: [] }));
    expect(el(f).querySelector('[data-vazia]')).not.toBeNull();
    f.destroy();

    const g = TestBed.createComponent(EsperandoGeralPage);
    g.detectChanges();
    http.expectOne('/api/equipe/esperando').flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    await bombear(g);
    expect(el(g).querySelector('[data-erro]')).not.toBeNull();
    el(g).querySelector<HTMLButtonElement>('[data-erro] button')!.click();
    http.expectOne('/api/equipe/esperando').flush(fila({ clientes_com_falha: 1 }));
    await bombear(g);
    expect(texto(el(g).querySelector('[data-clientes-com-falha]'))).toContain('Um cliente não pôde ser lido agora');
    expect(el(g).querySelectorAll('[data-conversa]').length).toBe(3);
  });

  it('a espera aparece com a cor da urgência e a atualização automática para ao sair da tela', async () => {
    const { f } = await abrir();
    const urgencias = Array.from(el(f).querySelectorAll('[data-urgencia]')).map((e) => e.getAttribute('data-urgencia'));
    // 8h (erro), 1h30 (erro) e 5 min (neutra), sobre o limite de 10 minutos
    expect(urgencias).toEqual(['erro', 'erro', 'neutra']);
    vi.advanceTimersByTime(INTERVALO_ESPERANDO_GERAL_MS);
    http.expectOne('/api/equipe/esperando').flush(fila());
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_ESPERANDO_GERAL_MS * 2);
    http.expectNone('/api/equipe/esperando');
  });

  it('uma falha da atualização automática mantém a fila na tela e avisa', async () => {
    const { f } = await abrir();
    vi.advanceTimersByTime(INTERVALO_ESPERANDO_GERAL_MS);
    http.expectOne('/api/equipe/esperando').flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    await bombear(f);
    expect(el(f).querySelectorAll('[data-conversa]').length).toBe(3);
    expect(el(f).querySelector('[data-sem-conexao]')).not.toBeNull();
  });
});
