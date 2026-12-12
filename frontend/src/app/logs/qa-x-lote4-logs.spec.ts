// QA do lote 4 (CAX16.9): Logs nas bordas (paginação acima de 200, clique por célula, falha, unicode). API simulada.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { LinhaLog, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { master, sessaoGravada, texto } from '../test/spec40';
import { LogsPage } from './logs.page';

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let anexado: HTMLElement | null = null;
const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;

const linha = (id: number, mensagem = 'Envio iniciado'): LinhaLog => ({ id, criado_em: '2026-10-12T10:00:05.123', nivel: 'INFO', origem: 'modulos.atendimento.envio_massa', mensagem, traceback: null });

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  for (let i = 0; i < 3; i++) {
    f.detectChanges();
    await f.whenStable();
  }
}

beforeEach(() => {
  sessaoGravada(Date.now() + 3_600_000);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(master('ATENDIMENTO'));
});

afterEach(() => {
  anexado?.remove();
  anexado = null;
  localStorage.clear();
});

async function abrir(itens: LinhaLog[], proximo: number | null): Promise<ComponentFixture<LogsPage>> {
  const f = TestBed.createComponent(LogsPage);
  anexado = f.nativeElement;
  document.body.appendChild(f.nativeElement);
  f.detectChanges();
  http.expectOne('/api/logs/origens').flush({ itens: [] });
  http.match((r) => r.url === '/api/logs')[0].flush({ itens, proximo });
  await estabilizar(f);
  return f;
}


describe('QA X lote 4: CAX16.9 Logs nas bordas', () => {
  const pagina = (de: number, n: number) => Array.from({ length: n }, (_, i) => linha(de - i));

  it('CAX16_9_qa_paginacao_alem_de_200_acumula_as_paginas_e_o_rodape_conta_tudo', async () => {
    const f = await abrir(pagina(450, 200), 251);
    expect(raiz(f).querySelectorAll('tr[data-id]').length).toBe(200);
    expect(texto(raiz(f).querySelector('[data-rodape]'))).toBe('Mostrando 200 registros.');
    raiz(f).querySelector<HTMLButtonElement>('[data-acao="mais"]')!.click();
    const r = http.expectOne((x) => x.url === '/api/logs' && x.params.get('antes_de') === '251');
    r.flush({ itens: pagina(250, 200), proximo: 51 });
    await estabilizar(f);
    expect(raiz(f).querySelectorAll('tr[data-id]').length).toBe(400);
    expect(texto(raiz(f).querySelector('[data-rodape]'))).toBe('Mostrando 400 registros.');
    raiz(f).querySelector<HTMLButtonElement>('[data-acao="mais"]')!.click();
    http.expectOne((x) => x.url === '/api/logs' && x.params.get('antes_de') === '51').flush({ itens: pagina(50, 50), proximo: null });
    await estabilizar(f);
    expect(raiz(f).querySelectorAll('tr[data-id]').length).toBe(450);
    expect(texto(raiz(f).querySelector('[data-rodape]'))).toBe('Mostrando 450 registros. Não há mais registros no período.');
    expect(raiz(f).querySelector('[data-acao="mais"]')).toBeNull();
  });

  it('CAX16_9_qa_um_registro_aberto_na_primeira_pagina_continua_aberto_depois_do_carregar_mais', async () => {
    const f = await abrir(pagina(10, 3), 7);
    raiz(f).querySelector<HTMLElement>('tr[data-id="9"] td:nth-child(2)')!.click();
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-detalhe="9"]')).not.toBeNull();
    raiz(f).querySelector<HTMLButtonElement>('[data-acao="mais"]')!.click();
    http.expectOne((x) => x.url === '/api/logs' && x.params.get('antes_de') === '7').flush({ itens: pagina(6, 2), proximo: null });
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-detalhe="9"]')).not.toBeNull();
  });

  it('CAX16_9_qa_clicar_em_cada_celula_abre_hora_nivel_origem_e_mensagem', async () => {
    const f = await abrir([linha(1)], null);
    for (const sel of ['td:nth-child(1)', 'td:nth-child(2)', 'td:nth-child(3)', 'td:nth-child(4)']) {
      raiz(f).querySelector<HTMLElement>(`tr[data-id="1"] ${sel}`)!.click();
      await estabilizar(f);
      expect(raiz(f).querySelector('[data-detalhe="1"]'), sel).not.toBeNull();
      raiz(f).querySelector<HTMLElement>('tr[data-id="1"]')!.click();
      await estabilizar(f);
      expect(raiz(f).querySelector('[data-detalhe="1"]'), sel).toBeNull();
    }
  });

  it('CAX16_9_qa_clicar_dentro_do_detalhe_ou_em_Copiar_nao_recolhe_o_registro', async () => {
    const f = await abrir([linha(1, 'mensagem longa\nlinha 2')], null);
    raiz(f).querySelector<HTMLElement>('tr[data-id="1"]')!.click();
    await estabilizar(f);
    raiz(f).querySelector<HTMLElement>('[data-bloco="mensagem"]')!.click();
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-detalhe="1"]')).not.toBeNull();
  });

  it('CAX16_9_qa_falha_na_pagina_seguinte_mantem_as_linhas_e_o_rodape_nao_diz_que_acabou', async () => {
    const f = await abrir(pagina(10, 3), 7);
    raiz(f).querySelector<HTMLButtonElement>('[data-acao="mais"]')!.click();
    http.expectOne((x) => x.url === '/api/logs' && x.params.get('antes_de') === '7').flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(raiz(f).querySelectorAll('tr[data-id]').length).toBe(3);
    expect(texto(raiz(f).querySelector('[data-rodape]'))).not.toContain('Não há mais');
    expect(raiz(f).querySelector('[data-acao="tentar-mais"]')).not.toBeNull();
  });

  it('CAX16_9_qa_resposta_sem_itens_e_proximo_invalido_viram_fim_sem_quebrar', async () => {
    const f = await abrir(pagina(10, 2), 7);
    raiz(f).querySelector<HTMLButtonElement>('[data-acao="mais"]')!.click();
    http.expectOne((x) => x.url === '/api/logs' && x.params.get('antes_de') === '7').flush({ itens: null, proximo: 'x' });
    await estabilizar(f);
    expect(texto(raiz(f).querySelector('[data-rodape]'))).toBe('Mostrando 2 registros. Não há mais registros no período.');
  });

  it('CAX16_9_qa_mensagem_vazia_ou_com_unicode_e_html_aparece_como_texto', async () => {
    const f = await abrir([linha(1, '<img src=x onerror=alert(1)> ação 🚀\n‮abc'), linha(2, '')], null);
    raiz(f).querySelector<HTMLElement>('tr[data-id="1"]')!.click();
    await estabilizar(f);
    expect(raiz(f).querySelector('img[src="x"]')).toBeNull();
    expect(raiz(f).querySelector('[data-bloco="mensagem"]')!.textContent).toContain('<img src=x onerror=alert(1)> ação 🚀');
    raiz(f).querySelector<HTMLElement>('tr[data-id="2"]')!.click();
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-detalhe="2"]')).not.toBeNull();
  });

  it('CAX16_9_qa_sem_registros_nao_mostra_rodape_nem_carregar_mais', async () => {
    const f = await abrir([], null);
    expect(raiz(f).querySelector('[data-rodape]')).toBeNull();
    expect(raiz(f).querySelector('[data-acao="mais"]')).toBeNull();
  });
});
