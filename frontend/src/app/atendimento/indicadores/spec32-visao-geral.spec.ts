// QA da spec 32 (painel): Visão geral com a coluna Modo, o atalho "Configurar" e os rótulos no lugar dos
// códigos (CA32.9, CA32.11), e o módulo atendimento/rotulos-pedido.ts (CA32.11, CA32.12).
// API simulada; dados sintéticos.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { authInterceptor } from '../../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../../core/auth.service';
import { Eu } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { NumerosService } from '../../numeros/numeros.service';
import { ROTULO_ERRO_PEDIDO as ERRO_REEXPORTADO } from '../../docs/integracao.service';
import { ROTULO_MODO } from '../atendimento.service';
import { ROTULO_DESCARTE_RESPOSTA, ROTULO_ERRO_PEDIDO, rotuloDoCodigo } from '../rotulos-pedido';
import { IndicadoresPage } from './indicadores.page';

@Component({ template: '' })
class Vazio {}

const URL = 'atendimento/indicadores';
const BASE = '/api/atendimento/indicadores';

interface LinhaSaude {
  numero_id: number;
  apelido: string;
  status: string;
  status_em: string | null;
  modo?: string;
  papel?: string;
}

const LINHAS: LinhaSaude[] = [
  { numero_id: 2, apelido: 'ana', status: 'conectado', status_em: null, modo: 'ia_primeiro', papel: 'atendimento' },
  { numero_id: 3, apelido: 'Carla', status: 'desconectado', status_em: null, modo: 'sombra', papel: 'atendimento' },
  { numero_id: 4, apelido: 'Duda', status: 'conectado', status_em: null, modo: 'desligado', papel: 'comandos' },
];

function indicadores(linhas: LinhaSaude[], falhas: string, descartes: string): Record<string, unknown> {
  const t = { mediana: null, p90: null, amostras: 0 };
  const z = {
    volume: { conversas_atendidas: 0, contatos_novos: 0, mensagens_recebidas: 0 },
    ia: { ligada: false, conversas: 0, resolvidas: 0, taxa: null },
    tempos: {
      rodadas: 0,
      respondidas_ia: 0,
      respondidas_colaborador: 0,
      sem_resposta: 0,
      primeira_resposta: t,
      primeira_resposta_ia: t,
      primeira_resposta_colaborador: t,
      espera_transferencia: t,
    },
    transferencias: { total: 0, por_motivo: [], sem_resposta: 0, com_realerta: 0 },
    fora_do_horario: { rodadas: 0, respondidas: 0 },
  };
  const porCodigo = JSON.parse(falhas) as Record<string, number>;
  const porMotivo = JSON.parse(descartes) as Record<string, number>;
  const soma = (m: Record<string, number>) => Object.values(m).reduce((a, b) => a + b, 0);
  return {
    ...z,
    periodo: { desde: '2026-10-20', ate: '2026-10-26', dias: 7 },
    numero_id: null,
    numeros: [{ numero_id: 2, apelido: 'ana' }],
    por_numero: [],
    por_dia: [],
    mapa_hora: [],
    saude: {
      numeros: { conectados: 2, ativos: linhas.length, lista: linhas },
      pedidos: 10,
      falhas: { total: soma(porCodigo), por_codigo: porCodigo },
      duracao_ms: { mediana: null, p90: null, amostras: 0 },
      descartadas: { total: soma(porMotivo), por_motivo: porMotivo },
    },
    sombra: { avaliadas: 0, boa: 0, taxa_boa: null },
    anterior: { ...z, desde: '2026-10-13', ate: '2026-10-19' },
    sem_resposta_min: 15,
  };
}

let http: HttpTestingController;

function eu(permissoes: Record<string, string>): Eu {
  return { tipo: 'usuario', id: 7, login: 'u', nome: 'U', trocar_senha: false, permissoes } as unknown as Eu;
}

async function abrir(
  quem: 'master' | Eu,
  linhas: LinhaSaude[] = LINHAS,
  falhas = '{}',
  descartes = '{}',
): Promise<RouterTestingHarness> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: URL, component: IndicadoresPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  if (quem === 'master') TestBed.inject(EuService).definirMaster();
  else TestBed.inject(EuService).eu.set(quem);
  TestBed.inject(NumerosService).lista.set([]);
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(URL);
  const app = TestBed.inject(ApplicationRef);
  const bombear = async () => {
    for (let i = 0; i < 4; i++) {
      h.detectChanges();
      app.tick();
      await new Promise((r) => setTimeout(r, 0));
    }
  };
  await bombear();
  for (const r of http.match((x) => x.url === BASE && !x.params.has('so_saude'))) {
    if (!r.cancelled) r.flush(indicadores(linhas, falhas, descartes));
  }
  for (const r of http.match((x) => x.url.startsWith(`${BASE}/sem-resposta`))) {
    if (!r.cancelled) r.flush({ total: 0, sem_resposta_min: 15, conversas: [] });
  }
  for (const p of http.match((x) => x.url === '/api/numeros')) p.flush([]);
  await bombear();
  return h;
}

function raiz(h: RouterTestingHarness): HTMLElement {
  return h.routeNativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function tabela(h: RouterTestingHarness): HTMLElement {
  return raiz(h).querySelector<HTMLElement>('[data-saude-numeros]')!;
}

function cabecalhos(h: RouterTestingHarness): string[] {
  return Array.from(tabela(h).querySelectorAll('thead th')).map(texto);
}

function linha(h: RouterTestingHarness, apelido: string): HTMLElement {
  return Array.from(tabela(h).querySelectorAll<HTMLElement>('tbody tr')).find(
    (l) => texto(l.querySelector('td')) === apelido,
  )!;
}

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

const VER = { atendimento_indicadores: 'ver' };

describe('Spec 32 CA32.7/CA32.8 na Visão geral: coluna Modo', () => {
  it('CA32_7_mostra_o_rotulo_do_modo_e_comandos_de_tarefas_para_quem_so_ve_indicadores', async () => {
    const h = await abrir(eu(VER));
    // Spec 38 (D10): "Status" virou "Conexão" e "Modo" virou "A IA responde agora?"; sem a função de ver a
    // configuração (aqui só indicadores) não há resumo, então a coluna cai no rótulo do modo
    expect(cabecalhos(h)).toEqual(['Número', 'Conexão', 'A IA responde agora?']);
    const modo = (a: string) => texto(linha(h, a).querySelector('[data-modo-do-numero]'));
    expect(modo('ana')).toBe(ROTULO_MODO.ia_primeiro);
    expect(modo('Carla')).toBe(ROTULO_MODO.sombra);
    expect(modo('Duda')).toBe('Comandos de tarefas');
  });

  it('CA32_7_servidor_antigo_sem_modo_mostra_traco_e_nao_quebra', async () => {
    const h = await abrir(
      eu(VER),
      LINHAS.map(({ modo: _m, papel: _p, ...resto }) => resto),
    );
    expect(texto(linha(h, 'ana').querySelector('[data-modo-do-numero]'))).toBe('—');
  });

  it('CA32_7_modo_desconhecido_aparece_como_veio_e_constructor_nao_casa_com_o_prototipo', async () => {
    const h = await abrir(eu(VER), [
      { numero_id: 2, apelido: 'ana', status: 'conectado', status_em: null, modo: 'constructor', papel: 'atendimento' },
      { numero_id: 3, apelido: 'Carla', status: 'conectado', status_em: null, modo: 'novo_modo', papel: 'atendimento' },
    ]);
    expect(texto(linha(h, 'ana').querySelector('[data-modo-do-numero]'))).toBe('constructor');
    expect(texto(linha(h, 'Carla').querySelector('[data-modo-do-numero]'))).toBe('novo_modo');
  });
});

describe('Spec 32 CA32.9 na Visão geral: Configurar', () => {
  it('CA32_9_com_conversas_e_config_cada_linha_leva_a_configuracao_do_numero', async () => {
    const h = await abrir(eu({ ...VER, atendimento_conversas: 'ver', atendimento_config: 'ver' }));
    expect(cabecalhos(h)).toEqual(['Número', 'Conexão', 'A IA responde agora?', 'Ações']);
    const a = linha(h, 'Carla').querySelector<HTMLAnchorElement>('a[data-acao="configurar"]')!;
    expect(a.getAttribute('aria-label')).toBe('Configurar Carla');
    expect(a.getAttribute('href')).toBe('/numeros/3'); // Spec 38 (CA38.5): a página do número
    expect(a.querySelector('i.pi-cog')).not.toBeNull();
  });

  it('CA32_9_com_conversas_e_bloqueios_tambem_aparece', async () => {
    const h = await abrir(eu({ ...VER, atendimento_conversas: 'ver', atendimento_bloqueios: 'ver' }));
    expect(tabela(h).querySelectorAll('a[data-acao="configurar"]').length).toBe(LINHAS.length);
  });

  for (const [nome, permissoes] of [
    ['so_indicadores', VER],
    ['config_sem_conversas', { ...VER, atendimento_config: 'editar' }],
    ['bloqueios_sem_conversas', { ...VER, atendimento_bloqueios: 'editar' }],
    ['conversas_sem_config_nem_bloqueios', { ...VER, atendimento_conversas: 'editar' }],
  ] as const) {
    it(`CA32_9_${nome}_sem_atalho_e_sem_coluna_de_acoes`, async () => {
      const h = await abrir(eu(permissoes));
      expect(tabela(h).querySelector('a[data-acao="configurar"]')).toBeNull();
      expect(cabecalhos(h)).toEqual(['Número', 'Conexão', 'A IA responde agora?']);
    });
  }

  // Spec 38 (D10): com a função de ver a configuração a coluna mostra o texto da D5 de cada número
  it('Spec 38 D10: "A IA responde agora?" usa o texto da D5 do resumo, cruzado com a conexão', async () => {
    const h = await abrir('master');
    const resumos = http.match((r) => r.url === '/api/atendimento/numeros/resumo');
    expect(resumos.length).toBeGreaterThan(0);
    const linhaResumo = (id: number, motivo: string) => ({
      numero_id: id,
      modo: 'ia_primeiro',
      papel: 'atendimento',
      horario: 'dentro',
      grupo_configurado: true,
      aguardando: 0,
      sugestoes_sem_avaliacao: 0,
      ia_responde: true,
      motivo,
    });
    resumos.forEach((r) => r.flush(LINHAS.map((l) => linhaResumo(l.numero_id, 'ia_primeiro'))));
    await new Promise((r) => setTimeout(r, 0));
    h.detectChanges();
    const qr = (a: string) => texto(linha(h, a).querySelector('[data-modo-do-numero]'));
    expect(qr('ana')).toBe('Sim: IA primeiro');
  });

  it('CA32_9_master_tem_o_atalho', async () => {
    const h = await abrir('master');
    expect(tabela(h).querySelectorAll('a[data-acao="configurar"]').length).toBe(LINHAS.length);
  });
});

describe('Spec 32 CA32.11: rótulos no lugar dos códigos na Saúde', () => {
  const lerCodigos = (h: RouterTestingHarness): { texto: string; title: string | null }[] =>
    Array.from(raiz(h).querySelectorAll<HTMLElement>('.otz-kpi__referencia span[title]')).map((s) => ({
      texto: texto(s),
      title: s.getAttribute('title'),
    }));

  it('CA32_11_falhas_e_descartes_mostram_o_rotulo_com_o_codigo_no_title', async () => {
    const h = await abrir(
      eu(VER),
      LINHAS,
      '{"timeout": 3, "sem_numero_comandos": 1, "http_5xx": 1200}',
      '{"humano_assumiu": 2, "interrompido": 1}',
    );
    const lidos = lerCodigos(h);
    expect(lidos).toEqual([
      { texto: 'Sem resposta no prazo 3', title: 'timeout' },
      { texto: 'Pedido de tarefa sem o número de comandos 1', title: 'sem_numero_comandos' },
      { texto: 'Erro no servidor da empresa (HTTP 5xx) 1.200', title: 'http_5xx' },
      { texto: 'o colaborador respondeu antes 2', title: 'humano_assumiu' },
      { texto: 'o sistema reiniciou antes do envio 1', title: 'interrompido' },
    ]);
    const corpo = texto(raiz(h));
    expect(corpo).not.toContain('sem_numero_comandos ');
    expect(corpo).not.toContain('humano_assumiu 2');
    expect(corpo).not.toContain('o bot reiniciou');
  });

  it('CA32_11_codigo_desconhecido_aparece_como_veio_e_proto_constructor_nao_casam_com_o_prototipo', async () => {
    const h = await abrir(
      eu(VER),
      LINHAS,
      '{"codigo_novo": 1, "__proto__": 2, "constructor": 3}',
      '{"toString": 1, "hasOwnProperty": 1}',
    );
    const lidos = lerCodigos(h);
    expect(lidos.map((l) => l.texto)).toEqual([
      'codigo_novo 1',
      '__proto__ 2',
      'constructor 3',
      'toString 1',
      'hasOwnProperty 1',
    ]);
    expect(texto(raiz(h))).not.toContain('function');
    expect(texto(raiz(h))).not.toContain('[object');
  });

  it('CA32_11_sem_falhas_nem_descartes_nao_lista_codigo_nenhum', async () => {
    const h = await abrir(eu(VER));
    expect(lerCodigos(h)).toEqual([]);
  });

  it('CA32_11_texto_com_html_no_codigo_nao_vira_elemento', async () => {
    const h = await abrir(eu(VER), LINHAS, '{"<img src=x onerror=alert(1)>": 1}', '{}');
    expect(raiz(h).querySelector('img[onerror]')).toBeNull();
    expect(lerCodigos(h)[0].texto).toBe('<img src=x onerror=alert(1)> 1');
  });
});

describe('Spec 32 CA32.11/CA32.12: rotulos-pedido.ts', () => {
  it('CA32_11_rotuloDoCodigo_usa_hasOwn', () => {
    const mapa = { a: 'Texto A' };
    expect(rotuloDoCodigo(mapa, 'a')).toBe('Texto A');
    expect(rotuloDoCodigo(mapa, 'b')).toBe('b');
    expect(rotuloDoCodigo(mapa, '')).toBe('');
    for (const k of ['__proto__', 'constructor', 'toString', 'hasOwnProperty', 'valueOf']) {
      expect(rotuloDoCodigo(mapa, k)).toBe(k);
      expect(rotuloDoCodigo(ROTULO_ERRO_PEDIDO, k)).toBe(k);
      expect(rotuloDoCodigo(ROTULO_DESCARTE_RESPOSTA, k)).toBe(k);
    }
  });

  it('CA32_12_erro_do_pedido_e_o_mesmo_mapa_na_documentacao_e_traz_o_codigo_novo', () => {
    expect(ERRO_REEXPORTADO).toBe(ROTULO_ERRO_PEDIDO);
    expect(ROTULO_ERRO_PEDIDO['sem_numero_comandos']).toBe('Pedido de tarefa sem o número de comandos');
    expect(ROTULO_ERRO_PEDIDO['timeout']).toBe('Sem resposta no prazo');
    expect(Object.keys(ROTULO_ERRO_PEDIDO).length).toBe(22);
  });

  it('CA32_12_descarte_da_resposta_mantem_os_rotulos_de_antes_exceto_o_sistema_reiniciou', () => {
    expect(ROTULO_DESCARTE_RESPOSTA).toEqual({
      humano_assumiu: 'o colaborador respondeu antes',
      cliente_mandou_mais: 'o cliente mandou outra mensagem antes',
      estado_mudou: 'a conversa saiu da IA antes',
      modo_mudou: 'o modo do número mudou antes',
      erro_envio: 'falha no envio pelo WhatsApp',
      interrompido: 'o sistema reiniciou antes do envio',
      interrompido_no_envio: 'o sistema reiniciou no meio do envio (não é refeito)',
      limite_hora: 'limite de respostas por hora do número',
      numero_inativo: 'o número foi desativado ou desconectou',
    });
    for (const t of Object.values(ROTULO_DESCARTE_RESPOSTA)) expect(t).not.toMatch(/\bbot\b/i);
  });
});
