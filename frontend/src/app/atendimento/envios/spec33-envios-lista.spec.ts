// QA da spec 33 (painel), CA33.8: a lista de envios em massa se atualiza sozinha enquanto houver envio
// em andamento (10 s), em silêncio, sem trocar a lista por erro, e para ao sair. Relógio falso do vitest.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { LoteEnvio } from '../../core/api';
import { EnviosListaPage } from './envios-lista.page';
import { INTERVALO_ENVIO_MS } from './envios.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/envios';
let http: HttpTestingController;

function lote(id: number, extra: Partial<LoteEnvio> = {}): LoteEnvio {
  return {
    id, numero_id: 1, numero_apelido: 'Número Exemplo', nome: `Envio ${id}`, estado: 'em_andamento', pausa_motivo: null,
    proximo_envio_em: '2026-10-25T10:15:30', intervalo_min_s: 30, intervalo_max_s: 200, janela_inicio: '08:00',
    janela_fim: '20:00', falhas_seguidas: 0, login: 'master', criado_em: '2026-10-25T09:00:00', encerrado_em: null,
    total: 3, contagens: { enviado: 1, pendente: 2 }, ...extra,
  };
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const txt = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

async function passar(f: ComponentFixture<unknown>, ms: number): Promise<void> {
  await vi.advanceTimersByTimeAsync(ms);
  f.detectChanges();
}

async function abrir(resposta: LoteEnvio[]): Promise<ComponentFixture<EnviosListaPage>> {
  const f = TestBed.createComponent(EnviosListaPage);
  f.detectChanges();
  http.expectOne(BASE).flush(resposta);
  f.detectChanges();
  await vi.advanceTimersByTimeAsync(0);
  f.detectChanges();
  return f;
}

beforeEach(() => {
  vi.useFakeTimers();
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  http.verify();
  vi.useRealTimers();
});

describe('CA33.8 polling da lista de envios', () => {
  it('CA33_8_intervalo_e_de_10_s', () => {
    expect(INTERVALO_ENVIO_MS).toBe(10_000);
  });

  it('CA33_8_com_envio_em_andamento_recarrega_a_cada_10_s_sem_carregando', async () => {
    const f = await abrir([lote(1)]);
    await passar(f, INTERVALO_ENVIO_MS - 1);
    http.expectNone(BASE);
    await passar(f, 1);
    const r = http.expectOne(BASE);
    // durante a recarga: sem "Carregando", a tabela continua
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    expect(txt(el(f))).not.toContain('Carregando os envios');
    expect(el(f).querySelector('[data-lote="1"]')).not.toBeNull();
    r.flush([lote(1, { contagens: { enviado: 2, pendente: 1 } })]);
    f.detectChanges();
    expect(txt(el(f).querySelector('[data-progresso]'))).toBe('2 de 3');
    // e de novo 10 s depois
    await passar(f, INTERVALO_ENVIO_MS);
    http.expectOne(BASE).flush([lote(1, { contagens: { enviado: 3 } })]);
    f.destroy();
  });

  it('CA33_8_sem_nenhum_em_andamento_nao_recarrega', async () => {
    const f = await abrir([lote(1, { estado: 'pausado' }), lote(2, { estado: 'concluido' }), lote(3, { estado: 'cancelado' })]);
    await passar(f, INTERVALO_ENVIO_MS * 5);
    http.expectNone(BASE);
    f.destroy();
  });

  it('CA33_8_lista_vazia_nao_recarrega', async () => {
    const f = await abrir([]);
    await passar(f, INTERVALO_ENVIO_MS * 3);
    http.expectNone(BASE);
    f.destroy();
  });

  it('CA33_8_quando_o_ultimo_em_andamento_conclui_o_polling_para', async () => {
    const f = await abrir([lote(1)]);
    await passar(f, INTERVALO_ENVIO_MS);
    http.expectOne(BASE).flush([lote(1, { estado: 'concluido', proximo_envio_em: null })]);
    f.detectChanges();
    expect(txt(el(f))).toContain('Concluído');
    await passar(f, INTERVALO_ENVIO_MS * 3);
    http.expectNone(BASE);
    f.destroy();
  });

  it('CA33_8_erro_500_no_polling_mantem_a_lista_e_nao_mostra_alerta_e_o_seguinte_funciona', async () => {
    const f = await abrir([lote(1)]);
    await passar(f, INTERVALO_ENVIO_MS);
    http.expectOne(BASE).flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(el(f).querySelector('[data-lote="1"]')).not.toBeNull();
    expect(txt(el(f))).not.toContain('Não conseguimos carregar');
    await passar(f, INTERVALO_ENVIO_MS);
    http.expectOne(BASE).flush([lote(1, { contagens: { enviado: 3 } })]);
    f.detectChanges();
    expect(txt(el(f).querySelector('[data-progresso]'))).toBe('3 de 3');
    f.destroy();
  });

  it('CA33_8_erro_de_rede_no_polling_tambem_e_ignorado', async () => {
    const f = await abrir([lote(1)]);
    await passar(f, INTERVALO_ENVIO_MS);
    http.expectOne(BASE).error(new ProgressEvent('error'));
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(txt(el(f))).not.toContain('Sem conexão');
    expect(el(f).querySelector('[data-lote="1"]')).not.toBeNull();
    f.destroy();
  });

  it('CA33_8_resposta_que_nao_e_lista_no_polling_nao_quebra', async () => {
    const f = await abrir([lote(1)]);
    await passar(f, INTERVALO_ENVIO_MS);
    http.expectOne(BASE).flush({ detail: 'ops' });
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    f.destroy();
  });

  it('CA33_8_nao_empilha_pedidos_se_o_anterior_ainda_nao_voltou', async () => {
    const f = await abrir([lote(1)]);
    await passar(f, INTERVALO_ENVIO_MS);
    const primeiro = http.expectOne(BASE);
    await passar(f, INTERVALO_ENVIO_MS * 3);
    http.expectNone(BASE); // o primeiro segue sem resposta: nenhum pedido novo
    primeiro.flush([lote(1)]);
    f.destroy();
  });

  it('CA33_8_ao_sair_da_tela_o_polling_para_e_a_resposta_em_voo_e_cancelada', async () => {
    const f = await abrir([lote(1)]);
    await passar(f, INTERVALO_ENVIO_MS);
    const emVoo = http.expectOne(BASE);
    f.destroy();
    expect(emVoo.cancelled).toBe(true);
    await vi.advanceTimersByTimeAsync(INTERVALO_ENVIO_MS * 5);
    http.expectNone(BASE);
  });

  it('CA33_8_erro_na_carga_inicial_continua_mostrando_o_erro_e_nao_faz_polling', async () => {
    const f = TestBed.createComponent(EnviosListaPage);
    f.detectChanges();
    http.expectOne(BASE).flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')).not.toBeNull();
    await passar(f, INTERVALO_ENVIO_MS * 3);
    http.expectNone(BASE);
    f.destroy();
  });

  it('CA33_8_tentar_de_novo_depois_do_erro_mostra_carregando_e_liga_o_polling', async () => {
    const f = TestBed.createComponent(EnviosListaPage);
    f.detectChanges();
    http.expectOne(BASE).flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    f.detectChanges();
    Array.from(el(f).querySelectorAll('button')).find((b) => txt(b) === 'Tentar de novo')!.click();
    f.detectChanges();
    http.expectOne(BASE).flush([lote(1)]);
    f.detectChanges();
    await passar(f, INTERVALO_ENVIO_MS);
    http.expectOne(BASE).flush([lote(1)]);
    f.destroy();
  });
});
