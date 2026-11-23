// QA da spec 33 (painel), CA33.6 e CA33.7: busca e filtro por número na lista de Conversas, feitos no
// painel (sem GET novo), contador, "Limpar filtros", "Mostrar mais" (100 por vez) e o seletor de número.
// API simulada; dados sintéticos.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Conversa, Eu, Numero } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { BLOCO_CONVERSAS, ConversasListaPage, filtrarConversas } from './conversas-lista.page';

class StatusFalso {
  readonly status = signal(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

function conversa(id: number, extra: Partial<Conversa> = {}): Conversa {
  return {
    id,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid: `55119000000${String(id).padStart(2, '0')}@s.whatsapp.net`,
    apelido: `Contato ${id}`,
    tipo_jid: 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Agente Exemplo',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: '2026-10-12T09:30:00',
    ...extra,
  };
}

function numero(id: number, apelido: string): Numero {
  return {
    id, instancia: `inst-${id}`, apelido, telefone: null, status: 'conectado', status_em: null, principal: id === 1,
    ativo: true, destino_padrao: null, conversas: 0,
  };
}

const BASE: Conversa[] = [
  conversa(1, { apelido: 'José Ângelo', jid: '5511911110001@s.whatsapp.net', numero_id: 1 }),
  conversa(2, { apelido: 'MARIA Souza', jid: '5511922220002@s.whatsapp.net', numero_id: 2, autorizada: false }),
  conversa(3, { apelido: null, jid: 'grupo-exemplo-3@g.us', tipo_jid: 'grupo', numero_id: 2 }),
  conversa(4, { apelido: 'Ação & Cia (x)', jid: '5511933330004@s.whatsapp.net', numero_id: 1, autorizada: false }),
];

function eu(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 7, login: 'maria', nome: 'Maria', trocar_senha: false, permissoes };
}

let http: HttpTestingController;
let f: ComponentFixture<ConversasListaPage>;

beforeEach(() => {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  http.verify();
});

const el = () => f.nativeElement as HTMLElement;
const txt = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const ids = () => Array.from(el().querySelectorAll('li[data-conversa]')).map((li) => li.getAttribute('data-conversa'));
const campo = () => el().querySelector<HTMLInputElement>('#conversas-busca');
const seletor = () => el().querySelector<HTMLSelectElement>('#conversas-numero');
const contagem = () => txt(el().querySelector('[data-contagem]'));

async function assentar(): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(
  lista: Conversa[],
  opcoes: { eu?: Eu | null; numeros?: Numero[] | 'erro' } = {},
): Promise<void> {
  if (opcoes.eu !== undefined) TestBed.inject(EuService).eu.set(opcoes.eu);
  f = TestBed.createComponent(ConversasListaPage);
  f.detectChanges();
  http.expectOne('/api/conversas').flush(lista);
  // Sem a função "numeros", o painel não pede /api/numeros
  const pedidos = http.match('/api/numeros');
  if (pedidos.length) {
    if (opcoes.numeros === 'erro') pedidos[0].flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    else pedidos[0].flush(opcoes.numeros ?? [numero(1, 'Principal'), numero(2, 'Vendas')]);
  }
  await assentar();
}

async function digitar(valor: string): Promise<void> {
  const c = campo()!;
  c.value = valor;
  c.dispatchEvent(new Event('input'));
  await assentar();
}

async function escolher(valor: string): Promise<void> {
  const s = seletor()!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
  await assentar();
}

// ==========================================================================================
describe('CA33.6 filtrarConversas (pura)', () => {
  it('CA33_6_vazio_devolve_tudo_e_lista_vazia_devolve_vazio', () => {
    expect(filtrarConversas(BASE, '', null).length).toBe(4);
    expect(filtrarConversas(BASE, '   ', null).length).toBe(4);
    expect(filtrarConversas([], 'x', 1)).toEqual([]);
  });

  it('CA33_6_apelido_sem_acento_e_sem_caixa_nos_dois_sentidos', () => {
    expect(filtrarConversas(BASE, 'jose angelo', null).map((c) => c.id)).toEqual([1]);
    expect(filtrarConversas(BASE, 'JOSÉ ÂNGELO', null).map((c) => c.id)).toEqual([1]);
    expect(filtrarConversas(BASE, 'maria', null).map((c) => c.id)).toEqual([2]);
    expect(filtrarConversas(BASE, 'acao', null).map((c) => c.id)).toEqual([4]);
  });

  it('CA33_6_pelo_jid_inclusive_de_grupo_e_apelido_nulo', () => {
    expect(filtrarConversas(BASE, 'grupo-exemplo', null).map((c) => c.id)).toEqual([3]);
    expect(filtrarConversas(BASE, '@G.US', null).map((c) => c.id)).toEqual([3]);
  });

  it('CA33_6_pelo_telefone_com_e_sem_mascara', () => {
    expect(filtrarConversas(BASE, '5511922220002', null).map((c) => c.id)).toEqual([2]);
    expect(filtrarConversas(BASE, '+55 (11) 92222-0002', null).map((c) => c.id)).toEqual([2]);
    expect(filtrarConversas(BASE, '92222', null).map((c) => c.id)).toEqual([2]);
  });

  it('CA33_6_termo_so_de_pontuacao_nao_casa_com_tudo_por_engano', () => {
    // "---" não tem dígitos: não pode virar "" e casar com todos os jids
    expect(filtrarConversas(BASE, '---', null)).toEqual([]);
    expect(filtrarConversas(BASE, '+', null)).toEqual([]);
    expect(filtrarConversas(BASE, '()', null)).toEqual([]);
  });

  it('CA33_6_caracteres_de_regex_e_texto_estranho_sao_literais', () => {
    expect(filtrarConversas(BASE, '(x)', null).map((c) => c.id)).toEqual([4]);
    expect(filtrarConversas(BASE, '.*', null)).toEqual([]);
    expect(filtrarConversas(BASE, '[', null)).toEqual([]);
    expect(filtrarConversas(BASE, '\\', null)).toEqual([]);
    expect(filtrarConversas(BASE, '日本語😀', null)).toEqual([]);
    expect(filtrarConversas(BASE, 'x'.repeat(100_000), null)).toEqual([]);
  });

  it('CA33_6_unicode_decomposto_casa_com_composto', () => {
    const l = [conversa(9, { apelido: 'José' })]; // e + acento combinante
    expect(filtrarConversas(l, 'josé', null).length).toBe(1);
    expect(filtrarConversas([conversa(9, { apelido: 'José' })], 'josé', null).length).toBe(1);
  });

  it('CA33_6_numero_filtra_pelo_numero_id_e_soma_com_a_busca', () => {
    expect(filtrarConversas(BASE, '', 2).map((c) => c.id)).toEqual([2, 3]);
    expect(filtrarConversas(BASE, 'maria', 2).map((c) => c.id)).toEqual([2]);
    expect(filtrarConversas(BASE, 'maria', 1)).toEqual([]);
    expect(filtrarConversas(BASE, '', 999)).toEqual([]);
  });

  it('CA33_6_numero_zero_nao_e_tratado_como_sem_filtro', () => {
    expect(filtrarConversas(BASE, '', 0)).toEqual([]);
  });

  it('CA33_6_nao_muda_a_lista_de_entrada', () => {
    const copia = JSON.stringify(BASE);
    filtrarConversas(BASE, 'maria', 2);
    expect(JSON.stringify(BASE)).toBe(copia);
  });
});

// ==========================================================================================
describe('CA33.6 tela: busca, número, contador e limpar', () => {
  it('CA33_6_campo_buscar_e_search_com_rotulo_visivel', async () => {
    await abrir(BASE);
    const c = campo()!;
    expect(c.type).toBe('search');
    const rotulo = el().querySelector<HTMLLabelElement>('label[for="conversas-busca"]')!;
    expect(txt(rotulo)).toBe('Buscar por nome ou número');
    expect(rotulo.classList.contains('otz-sr-only')).toBe(false);
  });

  it('CA33_6_digitar_filtra_e_o_contador_vira_N_de_M_sem_nenhum_GET', async () => {
    await abrir(BASE);
    expect(contagem()).toBe('4 conversas');
    await digitar('maria');
    expect(ids()).toEqual(['2']);
    expect(contagem()).toBe('1 de 4 conversas');
    await digitar('JOSE');
    expect(ids()).toEqual(['1']);
    http.expectNone(() => true);
  });

  it('CA33_6_busca_por_telefone_com_mascara_na_tela', async () => {
    await abrir(BASE);
    await digitar('+55 (11) 93333-0004');
    expect(ids()).toEqual(['4']);
  });

  it('CA33_6_apagar_a_busca_volta_o_contador_de_hoje', async () => {
    await abrir(BASE);
    await digitar('maria');
    await digitar('');
    expect(ids().length).toBe(4);
    expect(contagem()).toBe('4 conversas');
  });

  it('CA33_6_busca_so_com_espacos_nao_conta_como_filtro', async () => {
    await abrir(BASE);
    await digitar('    ');
    expect(ids().length).toBe(4);
    expect(contagem()).toBe('4 conversas');
  });

  it('CA33_6_seletor_numero_filtra_pelo_numero_id_sem_GET_e_soma_com_busca', async () => {
    await abrir(BASE);
    await escolher('2');
    expect(ids()).toEqual(['2', '3']);
    expect(contagem()).toBe('2 de 4 conversas');
    await digitar('maria');
    expect(ids()).toEqual(['2']);
    expect(contagem()).toBe('1 de 4 conversas');
    await escolher('');
    expect(ids()).toEqual(['2']);
    http.expectNone(() => true);
  });

  it('CA33_6_seletor_tem_todos_e_os_numeros_da_lista_de_numeros', async () => {
    await abrir(BASE);
    const rotulo = el().querySelector('label[for="conversas-numero"]');
    expect(txt(rotulo)).toBe('Número');
    expect(Array.from(seletor()!.options).map((o) => [o.value, txt(o)])).toEqual([
      ['', 'Todos'],
      ['1', 'Principal'],
      ['2', 'Vendas'],
    ]);
  });

  it('CA33_6_valor_invalido_no_seletor_vira_todos', async () => {
    await abrir(BASE);
    await escolher('2');
    seletor()!.value = '';
    seletor()!.dispatchEvent(new Event('change'));
    await assentar();
    expect(ids().length).toBe(4);
    await escolher('abc');
    expect(ids().length).toBe(4);
  });

  it('CA33_6_vazio_com_filtro_mostra_mensagem_e_limpar_filtros_volta_tudo_e_foca_a_busca', async () => {
    await abrir(BASE);
    await escolher('1');
    await digitar('zzz-nao-existe');
    expect(ids()).toEqual([]);
    const vazio = el().querySelector('[data-sem-resultado]')!;
    expect(txt(vazio)).toContain('Nenhuma conversa com esses filtros');
    expect(contagem()).toBe('0 de 4 conversas');
    // o campo e o seletor continuam na tela (não somem junto com a lista)
    expect(campo()).not.toBeNull();
    const limpar = Array.from(vazio.querySelectorAll('button')).find((b) => txt(b) === 'Limpar filtros')!;
    limpar.click();
    await assentar();
    expect(ids().length).toBe(4);
    expect(campo()!.value).toBe('');
    expect(seletor()!.value).toBe('');
    expect(contagem()).toBe('4 conversas');
    http.expectNone(() => true);
  });

  it('CA33_6_soma_com_o_filtro_de_autorizacao_que_vem_do_servidor', async () => {
    await abrir(BASE);
    await digitar('maria');
    // Pendentes: o servidor devolve só as pendentes (2 e 4); a busca continua valendo sobre elas
    el().querySelector<HTMLButtonElement>('button[data-filtro="pendentes"]')!.click();
    f.detectChanges();
    const r = http.expectOne((x) => x.url === '/api/conversas');
    expect(r.request.params.get('autorizada')).toBe('false');
    r.flush(BASE.filter((c) => !c.autorizada));
    await assentar();
    expect(ids()).toEqual(['2']);
    expect(contagem()).toBe('1 de 2 conversas');
    expect(campo()!.value).toBe('maria');
    // Autorizadas: Maria (pendente) não vem; vazio com filtro, não "Nenhuma conversa autorizada"
    el().querySelector<HTMLButtonElement>('button[data-filtro="autorizadas"]')!.click();
    f.detectChanges();
    http.expectOne((x) => x.url === '/api/conversas').flush(BASE.filter((c) => c.autorizada));
    await assentar();
    expect(ids()).toEqual([]);
    expect(txt(el().querySelector('[data-sem-resultado]'))).toContain('Nenhuma conversa com esses filtros');
  });

  it('CA33_6_lista_vazia_do_servidor_nao_mostra_busca_nem_limpar_filtros', async () => {
    await abrir([]);
    expect(campo()).toBeNull();
    expect(el().querySelector('[data-sem-resultado]')).toBeNull();
    expect(txt(el())).toContain('Nenhuma conversa ainda');
  });

  it('CA33_6_conversa_aberta_no_detalhe_continua_na_tela_mesmo_fora_do_filtro', async () => {
    // O detalhe é a rota filha; a lista só filtra a coluna da esquerda e não mexe no router-outlet
    await abrir(BASE);
    await digitar('maria');
    expect(el().querySelector('router-outlet')).not.toBeNull();
    expect(el().querySelector('.conversas__detalhe')).not.toBeNull();
  });

  it('CA33_6_html_no_termo_nao_vira_elemento', async () => {
    await abrir(BASE);
    await digitar('<img src=x onerror=alert(1)>');
    expect(el().querySelector('img[src="x"]')).toBeNull();
    expect(ids()).toEqual([]);
  });
});

// ==========================================================================================
describe('CA33.7 limite de 100 e seletor de número', () => {
  const muitas = (n: number) => Array.from({ length: n }, (_, i) => conversa(i + 1, { apelido: `Pessoa ${i + 1}` }));
  const maisBtn = () => el().querySelector<HTMLButtonElement>('[data-mostrar-mais]');

  it('CA33_7_bloco_e_100', () => {
    expect(BLOCO_CONVERSAS).toBe(100);
  });

  it('CA33_7_exatamente_100_mostra_100_e_sem_mostrar_mais', async () => {
    await abrir(muitas(100), { eu: null });
    expect(ids().length).toBe(100);
    expect(maisBtn()).toBeNull();
  });

  it('CA33_7_101_mostra_100_e_mostrar_mais_traz_o_101', async () => {
    await abrir(muitas(101));
    expect(ids().length).toBe(100);
    expect(contagem()).toBe('101 conversas');
    expect(txt(maisBtn())).toBe('Mostrar mais');
    maisBtn()!.click();
    await assentar();
    expect(ids().length).toBe(101);
    expect(maisBtn()).toBeNull();
    http.expectNone(() => true);
  });

  it('CA33_7_250_vai_de_100_a_200_a_250', async () => {
    await abrir(muitas(250));
    expect(ids().length).toBe(100);
    maisBtn()!.click();
    await assentar();
    expect(ids().length).toBe(200);
    maisBtn()!.click();
    await assentar();
    expect(ids().length).toBe(250);
    expect(maisBtn()).toBeNull();
  });

  it('CA33_7_mudar_a_busca_volta_o_limite_para_100', async () => {
    await abrir(muitas(250));
    maisBtn()!.click();
    await assentar();
    expect(ids().length).toBe(200);
    await digitar('Pessoa');
    expect(ids().length).toBe(100);
    expect(contagem()).toBe('250 de 250 conversas');
  });

  it('CA33_7_busca_com_mais_de_100_resultados_mostra_100_e_o_botao', async () => {
    const l = muitas(300);
    await abrir(l);
    await digitar('pessoa 1'); // 1, 10-19, 100-199 = 111
    expect(ids().length).toBe(100);
    expect(contagem()).toBe('111 de 300 conversas');
    expect(maisBtn()).not.toBeNull();
  });

  it('CA33_7_mudar_o_numero_e_limpar_tambem_voltam_o_limite_para_100', async () => {
    const l = muitas(300).map((c, i) => ({ ...c, numero_id: i % 2 ? 2 : 1 }));
    await abrir(l);
    maisBtn()!.click();
    await assentar();
    expect(ids().length).toBe(200);
    await escolher('1'); // 150 conversas
    expect(ids().length).toBe(100);
    maisBtn()!.click();
    await assentar();
    expect(ids().length).toBe(150);
  });

  it('CA33_7_duas_mil_conversas_nao_renderizam_mais_que_o_bloco', async () => {
    await abrir(muitas(2000));
    expect(el().querySelectorAll('li[data-conversa]').length).toBe(100);
  });

  it('CA33_7_seletor_aparece_com_a_funcao_numeros_e_dois_numeros', async () => {
    await abrir(BASE, { eu: eu({ conversas: 'ver', numeros: 'ver' }) });
    expect(seletor()).not.toBeNull();
  });

  it('CA33_7_seletor_nao_aparece_com_um_so_numero', async () => {
    await abrir(BASE, { numeros: [numero(1, 'Principal')] });
    expect(seletor()).toBeNull();
    expect(campo()).not.toBeNull();
  });

  it('CA33_7_seletor_nao_aparece_com_zero_numeros', async () => {
    await abrir(BASE, { numeros: [] });
    expect(seletor()).toBeNull();
  });

  it('CA33_7_seletor_nao_aparece_sem_a_funcao_numeros_e_nao_pede_api_numeros', async () => {
    TestBed.inject(EuService).eu.set(eu({ conversas: 'ver' }));
    f = TestBed.createComponent(ConversasListaPage);
    f.detectChanges();
    http.expectOne('/api/conversas').flush(BASE);
    http.expectNone('/api/numeros');
    await assentar();
    expect(seletor()).toBeNull();
    expect(campo()).not.toBeNull();
  });

  it('CA33_7_erro_ao_carregar_numeros_nao_derruba_a_lista_e_some_o_seletor', async () => {
    await abrir(BASE, { numeros: 'erro' });
    expect(ids().length).toBe(4);
    expect(seletor()).toBeNull();
    expect(el().querySelector('[role="alert"]')).toBeNull();
  });

  it('CA33_7_so_um_GET_de_numeros_e_um_de_conversas_ao_abrir', async () => {
    f = TestBed.createComponent(ConversasListaPage);
    f.detectChanges();
    expect(http.match('/api/conversas').length).toBe(1);
    expect(http.match('/api/numeros').length).toBe(1);
  });
});
