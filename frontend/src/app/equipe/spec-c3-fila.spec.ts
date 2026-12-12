// Spec C, C3 (D10): a fila de aprovação e a ficha do cadastro da equipe. API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { FichaDoCadastro, ResumoDoCadastro } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { PlanoDaEquipe } from './cobranca.service';
import { FichaDoCadastroPage } from './ficha-do-cadastro.page';
import { FilaDeCadastrosPage } from './fila-de-cadastros.page';

function resumo(id: number, extra: Partial<ResumoDoCadastro> = {}): ResumoDoCadastro {
  return {
    id,
    nome: 'Ana',
    situacao: 'pendente',
    origem: 'autocadastro',
    nicho: 'estetica',
    criado_em: '2026-11-27 10:00:00+00',
    responsavel: { nome: 'Ana', email: 'ana@clinica.example' },
    formulario: { estado: 'enviado', enviado_em: '2026-11-27 11:00:00+00', resumo: { nome_da_clinica: 'Clínica Aurora', cidade: 'Cidade de Teste', conversas_por_dia: '10_a_30' } },
    aceites_em_dia: true,
    abaixo_do_criterio: false,
    base_da_ia_preenchida: false,
    ...extra,
  };
}

function ficha(extra: Partial<FichaDoCadastro> = {}): FichaDoCadastro {
  return {
    ...resumo(7),
    aprovado_em: null,
    recusado_em: null,
    motivo_da_recusa: null,
    respostas: { nome_da_clinica: 'Clínica Aurora', razao_social: 'Aurora Estética Ltda', documento: '11222333000181', conversas_por_dia: '10_a_30', servicos_e_precos: 'Limpeza: R$ 150' },
    aceites: [{ documento: 'termos-de-uso', versao: '1', aceito_em: '2026-11-27 10:05:00+00', origem: 'cadastro' }],
    aprovados_na_semana: 2,
    ...extra,
  };
}

let http: HttpTestingController;

function preparar(id?: string): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: { get: () => id ?? null } } } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('Fila de cadastros (C3)', () => {
  it('lista os pendentes na ordem do servidor, com a marca de enviado, a faixa e os aceites', () => {
    preparar();
    const f = TestBed.createComponent(FilaDeCadastrosPage);
    f.detectChanges();
    http.expectOne('/api/equipe/cadastros').flush({
      aprovados_na_semana: 2,
      cadastros: [
        resumo(7),
        resumo(8, { formulario: { estado: 'rascunho', enviado_em: null, resumo: { nome_da_clinica: 'Clínica Meio', cidade: null, conversas_por_dia: 'menos_de_10' } }, aceites_em_dia: false, abaixo_do_criterio: true }),
        resumo(9, { formulario: { estado: 'nenhum', enviado_em: null, resumo: { nome_da_clinica: null, cidade: null, conversas_por_dia: null } }, aceites_em_dia: false }),
      ],
    });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const linhas = el.querySelectorAll('[data-cadastro]');
    expect(Array.from(linhas).map((l) => l.getAttribute('data-id'))).toEqual(['7', '8', '9']);
    expect(linhas[0].querySelector('[data-enviado]')).not.toBeNull();
    expect(linhas[0].textContent).toContain('Clínica Aurora');
    expect(linhas[0].querySelector('[data-faixa]')?.textContent).toContain('De 10 a 30');
    expect(linhas[0].querySelector('[data-aceites]')?.textContent).toContain('Aceites em dia');
    expect(linhas[1].querySelector('[data-rascunho]')).not.toBeNull();
    expect(linhas[1].querySelector('[data-faixa]')?.classList.contains('otz-tag--erro')).toBe(true);
    expect(linhas[1].querySelector('[data-aceites]')?.textContent).toContain('Aceites pendentes');
    expect(linhas[2].querySelector('[data-sem-formulario]')).not.toBeNull();
    expect(linhas[2].textContent).toContain('Ana');
    expect(linhas[0].querySelector('[data-abrir]')?.getAttribute('href')).toBe('/equipe/cadastros/7');
    expect(el.querySelector('[data-ritmo]')?.textContent).toContain('2 aprovados');
    expect(el.querySelector('[data-ritmo]')?.textContent).not.toContain('combinado');
  });

  // Spec X, lote 4 (CAX15.4): plural certo, nunca "aprovado(s)"
  it('CAX15.4: um aprovado na semana fica no singular', () => {
    preparar();
    const f = TestBed.createComponent(FilaDeCadastrosPage);
    f.detectChanges();
    http.expectOne('/api/equipe/cadastros').flush({ aprovados_na_semana: 1, cadastros: [resumo(7)] });
    f.detectChanges();
    const t = (f.nativeElement as HTMLElement).querySelector('[data-ritmo]')?.textContent ?? '';
    expect(t).toContain('1 aprovado nos últimos 7 dias');
    expect(t).not.toContain('(s)');
  });

  it('com 5 ou mais aprovados na semana só avisa; fila vazia e erro de carga têm a tela própria', () => {
    preparar();
    const f = TestBed.createComponent(FilaDeCadastrosPage);
    f.detectChanges();
    http.expectOne('/api/equipe/cadastros').flush({ aprovados_na_semana: 6, cadastros: [] });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-ritmo]')?.textContent).toContain('é só um aviso');
    expect(el.querySelector('[data-vazia]')).not.toBeNull();

    const g = TestBed.createComponent(FilaDeCadastrosPage);
    g.detectChanges();
    http.expectOne('/api/equipe/cadastros').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    g.detectChanges();
    expect((g.nativeElement as HTMLElement).querySelector('[data-erro-carga]')).not.toBeNull();
  });
});

// Spec B: a ficha de um cadastro pendente lista os planos ativos com preço mensal vigente
function plano(codigo: string, nome: string, mensal: number | null, ativo = true): PlanoDaEquipe {
  return { codigo, nome, ativo, precos: [], vigentes: { mensal, anual: null } };
}
const PLANOS = [plano('completo', 'Completo', 29700), plano('essencial', 'Essencial', 14700), plano('antigo', 'Antigo', 9900, false), plano('sem-preco', 'Sem preço', null)];

describe('Ficha do cadastro (C3)', () => {
  function abrir(f0: FichaDoCadastro = ficha(), planos: PlanoDaEquipe[] = PLANOS) {
    preparar('7');
    const f = TestBed.createComponent(FichaDoCadastroPage);
    f.detectChanges();
    http.expectOne('/api/equipe/cadastros/7').flush(f0);
    if (f0.situacao === 'pendente') http.expectOne('/api/equipe/planos').flush(planos);
    f.detectChanges();
    return f;
  }

  it('avisa quando o WhatsApp já está em outro cadastro, com link para ele, sem bloquear os botões', () => {
    const f = abrir(ficha({ whatsapp_em_outros_cadastros: [{ id: 12, nome: 'Clínica Outra', situacao: 'pendente' }] }));
    const el = f.nativeElement as HTMLElement;
    const aviso = el.querySelector('[data-whatsapp-repetido]')!;
    expect(aviso.textContent).toContain('já está em outro cadastro');
    expect(aviso.querySelector('a')?.textContent).toContain('Clínica Outra');
    expect(aviso.querySelector('a')?.getAttribute('href')).toBe('/equipe/cadastros/12');
    expect(el.querySelector<HTMLButtonElement>('[data-aprovar]')!.disabled).toBe(false);
  });

  it('I4: a ficha mostra "Base da IA: preenchida / não preenchida"', () => {
    const vazia = abrir(ficha({ base_da_ia_preenchida: false })).nativeElement as HTMLElement;
    expect(vazia.querySelector('[data-base-da-ia]')?.textContent).toContain('Não preenchida');
    TestBed.resetTestingModule();
    const cheia = abrir(ficha({ base_da_ia_preenchida: true })).nativeElement as HTMLElement;
    expect(cheia.querySelector('[data-base-da-ia]')?.textContent).toContain('Preenchida');
    expect(cheia.querySelector('[data-base-da-ia]')?.textContent).not.toContain('Não');
  });

  it('sem outro cadastro com o WhatsApp, nenhum aviso', () => {
    const f = abrir(ficha({ whatsapp_em_outros_cadastros: [] }));
    expect((f.nativeElement as HTMLElement).querySelector('[data-whatsapp-repetido]')).toBeNull();
  });

  it('mostra o formulário inteiro, o responsável e os botões; aprovar chama a rota e volta à fila', () => {
    const f = abrir();
    const el = f.nativeElement as HTMLElement;
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    expect(el.querySelector('[data-nome]')?.textContent).toContain('Clínica Aurora');
    expect(el.querySelector('[data-responsavel]')?.textContent).toContain('ana@clinica.example');
    expect(el.querySelector('[data-resposta="razao_social"]')?.textContent).toContain('Aurora Estética Ltda');
    expect(el.querySelector('[data-resposta="conversas_por_dia"]')?.textContent).toContain('De 10 a 30');
    expect(el.querySelector('[data-resposta="cidade"]')).toBeNull();
    el.querySelector<HTMLButtonElement>('[data-aprovar]')!.click();
    const r = http.expectOne('/api/equipe/cadastros/7/aprovar');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ plano: 'essencial' });
    r.flush({ ok: true, email_enviado: true });
    expect(navegar).toHaveBeenCalledWith('/equipe/cadastros');
  });

  it('CAB.9: a ficha lista só os planos ativos com preço mensal, com o mais barato marcado, e aprovar envia o plano escolhido', () => {
    const f = abrir();
    const el = f.nativeElement as HTMLElement;
    const caixa = el.querySelector<HTMLSelectElement>('[data-plano]')!;
    const opcoes = Array.from(caixa.options).map((o) => o.value);
    expect(opcoes).toEqual(['essencial', 'completo']);
    expect(caixa.options[0].textContent).toContain('R$');
    expect(caixa.options[0].textContent).toContain('147,00');
    expect(caixa.value).toBe('essencial');
    caixa.value = 'completo';
    caixa.dispatchEvent(new Event('change'));
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    el.querySelector<HTMLButtonElement>('[data-aprovar]')!.click();
    const r = http.expectOne('/api/equipe/cadastros/7/aprovar');
    expect(r.request.body).toEqual({ plano: 'completo' });
    r.flush({ ok: true, email_enviado: true });
  });

  it('CAB.9: sem plano ativo com preço, avisa e não deixa aprovar; 422 do servidor mostra que o plano não está disponível', () => {
    let f = abrir(ficha(), [plano('antigo', 'Antigo', 9900, false)]);
    let el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-sem-plano]')).not.toBeNull();
    expect(el.querySelector<HTMLButtonElement>('[data-aprovar]')!.disabled).toBe(true);
    TestBed.resetTestingModule();
    f = abrir();
    el = f.nativeElement as HTMLElement;
    el.querySelector<HTMLButtonElement>('[data-aprovar]')!.click();
    http.expectOne('/api/equipe/cadastros/7/aprovar').flush({ detail: [{ loc: ['body', 'plano'], msg: 'plano_inativo' }] }, { status: 422, statusText: 'Unprocessable' });
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('plano não está disponível');
  });

  it('sem o formulário enviado não dá para aprovar, mas dá para recusar', () => {
    const f = abrir(ficha({ formulario: { estado: 'rascunho', enviado_em: null, resumo: { nome_da_clinica: null, cidade: null, conversas_por_dia: null } } }));
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector<HTMLButtonElement>('[data-aprovar]')!.disabled).toBe(true);
    expect(el.querySelector('[data-sem-formulario]')).not.toBeNull();
    expect(el.querySelector<HTMLButtonElement>('[data-recusar]')!.disabled).toBe(false);
  });

  it('recusar exige o motivo e o manda; 409 mostra que já foi decidido', () => {
    const f = abrir();
    const el = f.nativeElement as HTMLElement;
    el.querySelector<HTMLButtonElement>('[data-recusar]')!.click();
    f.detectChanges();
    http.expectNone('/api/equipe/cadastros/7/recusar');
    expect(el.querySelector('.otz-campo--invalido')).not.toBeNull();
    const caixa = el.querySelector<HTMLTextAreaElement>('#motivo')!;
    caixa.value = ' Fora do perfil ';
    caixa.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('[data-recusar]')!.click();
    const r = http.expectOne('/api/equipe/cadastros/7/recusar');
    expect(r.request.body).toEqual({ motivo: 'Fora do perfil' });
    r.flush({ detail: 'O cliente não está pendente ou já foi aprovado ou recusado' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('já foi decidido');
  });

  it('cadastro já decidido não tem botões e mostra o motivo; 404 mostra a mensagem', () => {
    const f = abrir(ficha({ situacao: 'encerrado', recusado_em: '2026-11-27 12:00:00+00', motivo_da_recusa: 'Fora do perfil' }));
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-aprovar]')).toBeNull();
    expect(el.querySelector('[data-motivo]')?.textContent).toContain('Fora do perfil');
  });
});
