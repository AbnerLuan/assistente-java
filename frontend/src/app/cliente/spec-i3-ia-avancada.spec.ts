// Spec I3 (CAI3.2 e CAI3.3 no front): o bloco "IA (avançado)" que a equipe abre pelo "Ver como". Componente real, API simulada, dados sintéticos.
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { IaAvancadaPage } from './ia-avancada.page';
import { AgenteDoNumero } from './ia-avancada.service';

const NUMERO = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'Recepção',
  status: 'conectado',
} as Numero;

const AJUSTES = {
  proprios: {
    ia_modelo: null,
    limite_diario_usd: 2.5,
    agrupamento_s: null,
    carencia_s: null,
    retorno_ia_min: null,
    max_respostas_hora: null,
    max_turnos_ia: null,
  },
  padrao: {
    ia_modelo: 'claude-sonnet-5',
    limite_diario_usd: 1,
    agrupamento_s: 8,
    carencia_s: 120,
    retorno_ia_min: 30,
    max_respostas_hora: 30,
    max_turnos_ia: 12,
  },
};

const COM_MODELO_NOVO: AgenteDoNumero = {
  numero_id: 7,
  segmento: 'estetica',
  nome_do_modelo: 'Estética',
  versao_do_cliente: 2,
  versao_publicada: 3,
  atualizacao: {
    de: 2,
    para: 3,
    diferencas: [
      { campo: 'ia_instrucoes', situacao: 'atualiza', antes: 'a', depois: 'b' },
      { campo: 'ia_base', situacao: 'mantem', antes: 'a', depois: 'b' },
    ],
  },
  ajustes: AJUSTES,
  historico: [{ quando: '2026-11-29 12:00:00+00', quem: 'equipe:ju', acao: 'Modelo aplicado' }],
};

let http: HttpTestingController;

function preparar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
}

async function abrir(
  agente: AgenteDoNumero = COM_MODELO_NOVO,
): Promise<{ el: HTMLElement; fixture: ComponentFixture<IaAvancadaPage> }> {
  const fixture = TestBed.createComponent(IaAvancadaPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush([NUMERO]);
  await estabilizar(fixture, 3);
  http.expectOne('/api/atendimento/numeros/7/agente').flush(agente);
  http
    .expectOne('/api/atendimento/numeros/7/config')
    .flush({ ia_instrucoes: 'Instruções do cliente', ia_base: 'Base do cliente' });
  await estabilizar(fixture, 2);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

beforeEach(preparar);
afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('IA (avançado) na ficha (I3)', () => {
  it('mostra "Modelo vN disponível" com a diferença por campo e os ajustes próprios ao lado do padrão', async () => {
    const { el } = await abrir();
    expect(texto(el.querySelector('[data-modelo-disponivel]'))).toBe(
      'Modelo v3 disponível (cliente na v2)',
    );
    expect(texto(el.querySelector('[data-campo=ia_instrucoes]'))).toContain(
      'o Aplicar troca pelo texto novo',
    );
    expect(texto(el.querySelector('[data-campo=ia_base]'))).toContain(
      'o cliente escreveu o dele; fica como está',
    );
    expect(texto(el.querySelector('[data-ajuste=limite_diario_usd]'))).toBe(
      'R$ 13,75 (próprio; padrão R$ 5,50)',
    );
    expect(texto(el.querySelector('[data-ajuste=max_turnos_ia]'))).toBe('padrão: 12');
    expect((el.querySelector('#ia-instrucoes') as HTMLTextAreaElement).value).toBe(
      'Instruções do cliente',
    );
    expect(texto(el.querySelector('[data-historico]'))).toContain('equipe:ju');
  });

  it('CAU5.15.8 o limite diário aparece em reais, pela cotação guardada, e nunca em US$', async () => {
    localStorage.setItem('assistente.cotacao_usd_brl', '6');
    const { el } = await abrir();
    expect(texto(el.querySelector('[data-ajuste=limite_diario_usd]'))).toBe('R$ 15,00 (próprio; padrão R$ 6,00)');
    expect(texto(el.querySelector('[data-bloco=ajustes]'))).not.toContain('US$');
    expect(texto(el.querySelector('[data-bloco=ajustes]'))).toContain('Limite diário (R$)');
  });

  it('"Aplicar" chama a rota do número, mostra o que foi atualizado e recarrega', async () => {
    const { el, fixture } = await abrir();
    (el.querySelector('[data-aplicar]') as HTMLButtonElement).click();
    const r = http.expectOne('/api/atendimento/numeros/7/agente/aplicar');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ para: 3 });
    r.flush({ atualizados: ['ia_instrucoes'], mantidos: ['ia_base'], versao: 3 });
    await estabilizar(fixture, 2);
    expect(texto(el.querySelector('[data-feito]'))).toContain(
      'Modelo v3 aplicado: 1 atualizado(s), 1 mantido(s)',
    );
    http
      .expectOne('/api/atendimento/numeros/7/agente')
      .flush({ ...COM_MODELO_NOVO, versao_do_cliente: 3, atualizacao: null });
    http
      .expectOne('/api/atendimento/numeros/7/config')
      .flush({ ia_instrucoes: 'novo', ia_base: 'Base do cliente' });
    await estabilizar(fixture, 2);
    expect(el.querySelector('[data-em-dia]')).not.toBeNull();
    expect(el.querySelector('[data-aplicar]')).toBeNull();
  });

  it('salva instruções e base pela rota de configuração do número e mostra o erro do servidor', async () => {
    const { el, fixture } = await abrir();
    const campo = el.querySelector('#ia-base') as HTMLTextAreaElement;
    campo.value = 'Base nova';
    campo.dispatchEvent(new Event('input', { bubbles: true }));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-contador=base]'))).toBe('9 caracteres');
    (el.querySelector('[data-salvar]') as HTMLButtonElement).click();
    const r = http.expectOne('/api/atendimento/numeros/7/config');
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({
      ia_instrucoes: 'Instruções do cliente',
      ia_base: 'Base nova',
    });
    r.flush({ detail: 'Acesso somente para leitura' }, { status: 403, statusText: 'Forbidden' });
    await estabilizar(fixture, 2);
    expect(texto(el.querySelector('[data-erro=acao]'))).toContain('Acesso somente para leitura');
  });

  it('CAU5.14.3 com ia_editavel_aqui falso: instruções e base só leitura, sem Salvar, e o botão leva ao Configurar a IA', async () => {
    const fixture = TestBed.createComponent(IaAvancadaPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([NUMERO]);
    await estabilizar(fixture, 3);
    http.expectOne('/api/atendimento/numeros/7/agente').flush(COM_MODELO_NOVO);
    http.expectOne('/api/atendimento/numeros/7/config').flush({ ia_instrucoes: 'Instruções do cliente', ia_base: 'Base do cliente', ia_editavel_aqui: false });
    await estabilizar(fixture, 2);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('#ia-instrucoes')).toBeNull();
    expect(el.querySelector('[data-salvar]')).toBeNull();
    expect(texto(el.querySelector('[data-texto="instrucoes"]'))).toBe('Instruções do cliente');
    expect(el.querySelector('[data-bloco=textos] [data-editar-no-configurar]')).not.toBeNull();
    http.expectNone((r) => r.method === 'PUT');
  });

  it('a prévia mostra os blocos do contexto como a IA os recebe, com as versões', async () => {
    const { el, fixture } = await abrir();
    (el.querySelector('[data-ver-previa]') as HTMLButtonElement).click();
    http.expectOne('/api/atendimento/numeros/7/contexto').flush({
      regras_fixas_versao: 4,
      segmento: 'estetica',
      segmento_versao: 2,
      system: [
        { type: 'text', text: 'Regras fixas' },
        { type: 'text', text: 'Instruções do cliente' },
      ],
    });
    await estabilizar(fixture, 2);
    expect(texto(el.querySelector('[data-versoes-previa]'))).toContain('Regras fixas v4');
    expect(el.querySelectorAll('[data-bloco-da-previa]').length).toBe(2);
  });

  it('sem modelo aplicado, avisa e não oferece Aplicar', async () => {
    const { el } = await abrir({
      ...COM_MODELO_NOVO,
      segmento: null,
      nome_do_modelo: null,
      versao_do_cliente: null,
      versao_publicada: null,
      atualizacao: null,
    });
    expect(el.querySelector('[data-sem-modelo]')).not.toBeNull();
    expect(el.querySelector('[data-aplicar]')).toBeNull();
  });

  it('sem número, mostra o estado vazio único de antes de conectar (spec X, lote 2)', async () => {
    const fixture = TestBed.createComponent(IaAvancadaPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([]);
    await estabilizar(fixture, 2);
    expect(fixture.nativeElement.querySelector('[data-antes-de-conectar]')).not.toBeNull();
  });
});

describe('CAI2.4: explicação das camadas na ficha (IA avançado)', () => {
  const descricao = (el: HTMLElement, chave: string) => {
    const b = el.querySelector(`app-ajuda[data-ajuda="${chave}"] button`)!;
    return document.getElementById(b.getAttribute('aria-describedby')!)!.textContent!.trim();
  };

  it('tem ícone (botão com aria-label) no modelo do segmento, no que é do cliente e nos ajustes', async () => {
    const { el } = await abrir();
    for (const chave of ['ia.camada.segmento.regras', 'ia.camada.segmento.textos', 'ia.camada.cliente', 'ia.camada.ajustes']) {
      const b = el.querySelector(`app-ajuda[data-ajuda="${chave}"] button`);
      expect(b, chave).not.toBeNull();
      expect(b!.getAttribute('aria-label')).toMatch(/^Ajuda: /);
    }
    expect(descricao(el, 'ia.camada.segmento.textos')).toContain('Aplicar');
    expect(descricao(el, 'ia.camada.cliente')).toContain('Valem só para ele');
    expect(descricao(el, 'ia.camada.ajustes')).toContain('Ainda não são aplicados aos números');
  });
});
