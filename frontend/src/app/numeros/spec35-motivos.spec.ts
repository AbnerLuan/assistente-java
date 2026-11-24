// QA da spec 35 (painel), CA35.9: o rótulo e a dica de cada motivo em Números e o aviso de celular
// pareado duas vezes. API simulada; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Numero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { NumerosPage } from './numeros.page';
import { NumerosService, dicaDoMotivo } from './numeros.service';

@Component({ template: '' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>({
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil: 'ATENDIMENTO',
  } as Status);
  readonly erro = signal(false);
  atualizar = vi.fn();
}

function numero(id: number, extra: Partial<Numero> = {}): Numero {
  return {
    id,
    instancia: `atend-exemplo-${id}`,
    apelido: `Número ${id}`,
    telefone: `55119000000${String(id).padStart(2, '0')}`,
    status: 'desconectado',
    status_em: '2026-10-16T09:30:00',
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}

let http: HttpTestingController;

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>): Promise<void> {
  for (let i = 0; i < 3; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(lista: Numero[]): Promise<ComponentFixture<NumerosPage>> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).definirMaster();
  TestBed.inject(NumerosService).lista.set([]);
  const f = TestBed.createComponent(NumerosPage);
  await bombear(f);
  http.expectOne((r) => r.method === 'GET' && r.url === '/api/numeros').flush(lista);
  await bombear(f);
  return f;
}

function linha(f: ComponentFixture<unknown>, id: number): HTMLElement {
  return (f.nativeElement as HTMLElement).querySelector<HTMLElement>(`tr[data-numero="${id}"]`)!;
}

describe('CA35.9 dica e aviso por motivo em Números', () => {
  it('CA35_9_sessao_encerrada_mostra_leia_o_qr_de_novo', async () => {
    const f = await abrir([numero(1, { motivo: 'sessao_encerrada' })]);
    expect(texto(linha(f, 1).querySelector('[data-dica-motivo]'))).toBe(
      'Sessão encerrada no celular: leia o QR de novo',
    );
  });

  it('CA35_9_reconectando_traz_o_horario_da_proxima_tentativa', async () => {
    const iso = '2026-10-26T14:07:00';
    const hora = new Date(iso).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
    const f = await abrir([numero(1, { motivo: 'reconectando', proxima_tentativa: iso })]);
    expect(texto(linha(f, 1).querySelector('[data-dica-motivo]'))).toBe(
      `Conexão caiu: reconectando sozinho (próxima tentativa às ${hora})`,
    );
  });

  it('CA35_9_reconectando_sem_horario_ou_com_horario_invalido_nao_mostra_NaN', async () => {
    const f = await abrir([
      numero(1, { motivo: 'reconectando', proxima_tentativa: null }),
      numero(2, { motivo: 'reconectando', proxima_tentativa: 'lixo' }),
    ]);
    for (const id of [1, 2]) {
      const t = texto(linha(f, id).querySelector('[data-dica-motivo]'));
      expect(t).toBe('Conexão caiu: reconectando sozinho');
      expect(t).not.toMatch(/NaN|Invalid|undefined/);
    }
  });

  it('CA35_9_conflito_mostra_servidor_vai_reiniciar', async () => {
    const f = await abrir([numero(1, { motivo: 'conflito' })]);
    expect(texto(linha(f, 1).querySelector('[data-dica-motivo]'))).toBe(
      'Conflito de sessão: o servidor vai reiniciar a conexão',
    );
  });

  it('CA35_9_motivo_null_ausente_ou_desconhecido_nao_mostra_dica', async () => {
    const f = await abrir([numero(1, { motivo: null }), numero(2), numero(3, { motivo: 'inventado' as never })]);
    for (const id of [1, 2, 3]) expect(linha(f, id).querySelector('[data-dica-motivo]')).toBeNull();
  });

  it('CA35_9_aviso_de_pareamento_duplicado_aparece_com_o_texto_e_sem_aviso_nao_aparece', async () => {
    const aviso = 'Este celular também está conectado na instância atend-outro';
    const f = await abrir([numero(1, { status: 'conectado', aviso }), numero(2, { status: 'conectado', aviso: null })]);
    expect(texto(linha(f, 1).querySelector('[data-aviso-duplicado]'))).toBe(aviso);
    expect(linha(f, 2).querySelector('[data-aviso-duplicado]')).toBeNull();
  });

  it('CA35_9_aviso_com_html_hostil_e_texto_puro', async () => {
    const f = await abrir([numero(1, { aviso: '<img src=x onerror=alert(1)>' })]);
    const el = linha(f, 1);
    expect(el.querySelector('img')).toBeNull();
    expect(texto(el.querySelector('[data-aviso-duplicado]'))).toContain('<img');
  });

  it('CA35_9_dicaDoMotivo_funcao_pura', () => {
    expect(dicaDoMotivo({ motivo: null, proxima_tentativa: null })).toBeNull();
    expect(dicaDoMotivo({ motivo: undefined, proxima_tentativa: null })).toBeNull();
  });
});
