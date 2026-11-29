// Spec M (CAM2.1, CAM2.2, CAM2.3 no painel): a seção Memória da conversa e "Lembrar dos contatos" do número. Componentes reais, API simulada
// (HttpTestingController), só dados sintéticos. Nenhum texto com o termo antigo para o negócio.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Eu, MemoriaDoContato, MemoriaDoNumero } from '../core/api';
import { EuService } from '../core/eu.service';
import { estabilizar, texto } from '../test/spec40';
import { LembrarDosContatos } from './lembrar-dos-contatos';
import { MemoriaDoContatoSecao } from './memoria-do-contato';

let http: HttpTestingController;

function eu(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 9, login: 'bia@exemplo.example.com', nome: 'Bia', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes };
}

function memoria(parcial: Partial<MemoriaDoContato> = {}): MemoriaDoContato {
  return {
    chave_ativa: true,
    lembrar: true,
    nome_preferido: 'Aninha',
    sobre: 'Cliente antiga.',
    resumo: 'Veio em outubro.',
    atualizado_em: '2026-10-15T13:00:00',
    fatos: [
      { id: 1, texto: 'Interesse em limpeza de pele', origem: 'auto', criado_em: '2026-10-15T13:00:00', atualizado_em: '2026-10-15T13:00:00' },
      { id: 2, texto: 'Prefere terça', origem: 'manual', criado_em: '2026-10-15T13:00:00', atualizado_em: '2026-10-15T13:00:00' },
    ],
    ...parcial,
  };
}

function preparar(permissoes: Eu['permissoes']): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(eu(permissoes));
}

async function abrir(permissoes: Eu['permissoes'], m: MemoriaDoContato) {
  preparar(permissoes);
  const fixture = TestBed.createComponent(MemoriaDoContatoSecao);
  fixture.componentRef.setInput('conversaId', 7);
  await estabilizar(fixture);
  http.expectOne('/api/atendimento/conversas/7/memoria').flush(m);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

afterEach(() => {
  localStorage.clear();
  vi.restoreAllMocks();
});

describe('CAM2.1: a seção Memória da conversa', () => {
  it('mostra nome, sobre, resumo, fatos e "Atualizado em", com o aviso do que nunca é guardado', async () => {
    const { el, fixture } = await abrir({ atendimento_conversas: 'editar' }, memoria());
    expect(texto(el.querySelector('[data-memoria-texto]'))).toContain('Nunca guarda saúde, documentos');
    expect((el.querySelector('#memoria-nome') as HTMLInputElement).value).toBe('Aninha');
    expect((el.querySelector('#memoria-sobre') as HTMLTextAreaElement).value).toBe('Cliente antiga.');
    expect((el.querySelector('#memoria-resumo') as HTMLTextAreaElement).value).toBe('Veio em outubro.');
    const fatos = Array.from(el.querySelectorAll('[data-fato-texto]')).map((e) => texto(e));
    expect(fatos).toEqual(['Interesse em limpeza de pele', 'Prefere terça']);
    expect(texto(el.querySelector('[data-memoria-atualizado]'))).toContain('Atualizado em');
    fixture.destroy();
  });

  it('adicionar fato envia o texto e recarrega; o erro de campo do servidor aparece sem o nome técnico', async () => {
    const { el, fixture } = await abrir({ atendimento_conversas: 'editar' }, memoria());
    const campo = el.querySelector('#memoria-fato-novo') as HTMLInputElement;
    campo.value = 'Quer horário depois das 18h';
    campo.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    (el.querySelector('[data-fato-adicionar]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/atendimento/conversas/7/memoria/fatos');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ texto: 'Quer horário depois das 18h' });
    req.flush({ detail: [{ loc: ['body', 'texto'], msg: 'Esse tipo de informação não é guardado na memória.' }] }, { status: 422, statusText: 'Unprocessable' });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="memoria"]'))).toContain('não é guardado');
    fixture.destroy();
  });

  it('editar e apagar um fato chamam as rotas do fato', async () => {
    const { el, fixture } = await abrir({ atendimento_conversas: 'editar' }, memoria());
    (el.querySelector('[data-fato-editar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const campo = el.querySelector('[data-fato-campo]') as HTMLInputElement;
    campo.value = 'Interesse em peeling';
    campo.dispatchEvent(new Event('input'));
    (el.querySelector('[data-fato-salvar]') as HTMLButtonElement).click();
    const put = http.expectOne('/api/atendimento/conversas/7/memoria/fatos/1');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ texto: 'Interesse em peeling' });
    put.flush({});
    await estabilizar(fixture);
    http.expectOne('/api/atendimento/conversas/7/memoria').flush(memoria());
    await estabilizar(fixture);
    (el.querySelectorAll('[data-fato-apagar]')[1] as HTMLButtonElement).click();
    const del = http.expectOne('/api/atendimento/conversas/7/memoria/fatos/2');
    expect(del.request.method).toBe('DELETE');
    del.flush({ ok: true });
    await estabilizar(fixture);
    http.expectOne('/api/atendimento/conversas/7/memoria').flush(memoria());
    fixture.destroy();
  });

  it('salvar nome, sobre e resumo manda só o que mudou', async () => {
    const { el, fixture } = await abrir({ atendimento_conversas: 'editar' }, memoria());
    const nome = el.querySelector('#memoria-nome') as HTMLInputElement;
    nome.value = 'Ana';
    nome.dispatchEvent(new Event('input'));
    await estabilizar(fixture);
    (el.querySelector('[data-salvar-textos]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/atendimento/conversas/7/memoria');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ nome_preferido: 'Ana' });
    req.flush(memoria({ nome_preferido: 'Ana' }));
    fixture.destroy();
  });

  it('quem só vê não tem botões de escrita', async () => {
    const { el, fixture } = await abrir({ atendimento_conversas: 'ver' }, memoria());
    expect(el.querySelector('[data-fato-editar]')).toBeNull();
    expect(el.querySelector('[data-fato-apagar]')).toBeNull();
    expect(el.querySelector('[data-fato-form]')).toBeNull();
    expect(el.querySelector('[data-apagar-tudo]')).toBeNull();
    fixture.destroy();
  });
});

describe('CAM2.2: apagar memória deste contato', () => {
  it('pede confirmação, apaga tudo e recarrega a memória vazia', async () => {
    const { el, fixture } = await abrir({ atendimento_conversas: 'editar' }, memoria());
    (el.querySelector('[data-apagar-tudo]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-apagar-confirmacao]'))).toContain('Não dá para desfazer');
    http.expectNone('/api/atendimento/conversas/7/memoria');
    (el.querySelector('[data-apagar-confirmar]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/atendimento/conversas/7/memoria');
    expect(req.request.method).toBe('DELETE');
    req.flush({ ok: true });
    await estabilizar(fixture);
    http.expectOne('/api/atendimento/conversas/7/memoria').flush(memoria({ nome_preferido: null, sobre: '', resumo: '', fatos: [], atualizado_em: null }));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-fatos-vazio]'))).toBe('Nenhum fato guardado.');
    expect(el.querySelector('[data-apagar-tudo]')).toBeNull();
    fixture.destroy();
  });

  it('cancelar a confirmação não chama a rota', async () => {
    const { el, fixture } = await abrir({ atendimento_conversas: 'editar' }, memoria());
    (el.querySelector('[data-apagar-tudo]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-apagar-cancelar]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-apagar-confirmacao]')).toBeNull();
    http.verify();
    fixture.destroy();
  });

  it('com a chave geral desligada e nada guardado a seção não aparece; com algo guardado só lê e apaga', async () => {
    const vazia = await abrir({ atendimento_conversas: 'editar' }, memoria({ chave_ativa: false, lembrar: false, nome_preferido: null, sobre: '', resumo: '', fatos: [], atualizado_em: null }));
    expect(vazia.el.querySelector('[data-memoria]')).toBeNull();
    vazia.fixture.destroy();
    TestBed.resetTestingModule();
    const antiga = await abrir({ atendimento_conversas: 'editar' }, memoria({ chave_ativa: false, lembrar: false }));
    expect(antiga.el.querySelector('[data-memoria]')).not.toBeNull();
    expect(antiga.el.querySelector('[data-fato-form]')).toBeNull();
    expect(antiga.el.querySelector('[data-fato-editar]')).toBeNull();
    expect(antiga.el.querySelector('[data-apagar-tudo]')).not.toBeNull();
    antiga.fixture.destroy();
  });
});

describe('CAM2.3: Lembrar dos contatos entre conversas', () => {
  async function abrirOpcao(permissoes: Eu['permissoes'], estado: MemoriaDoNumero) {
    preparar(permissoes);
    const fixture = TestBed.createComponent(LembrarDosContatos);
    fixture.componentRef.setInput('numeroId', 3);
    await estabilizar(fixture);
    http.expectOne('/api/atendimento/numeros/3/memoria').flush(estado);
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('Sim e Não gravam na hora, com a frase do que é guardado e do que nunca é', async () => {
    const { el, fixture } = await abrirOpcao({ cliente_config: 'editar' }, { numero_id: 3, chave_ativa: true, lembrar: false });
    expect(texto(el.querySelector('[data-lembrar-texto]'))).toContain('Nunca guarda saúde');
    expect((el.querySelector('[data-lembrar-nao]') as HTMLElement).getAttribute('aria-checked')).toBe('true');
    (el.querySelector('[data-lembrar-sim]') as HTMLButtonElement).click();
    const req = http.expectOne('/api/atendimento/numeros/3/memoria');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ lembrar: true });
    req.flush({ numero_id: 3, chave_ativa: true, lembrar: true });
    await estabilizar(fixture);
    expect((el.querySelector('[data-lembrar-sim]') as HTMLElement).getAttribute('aria-checked')).toBe('true');
    (el.querySelector('[data-lembrar-nao]') as HTMLButtonElement).click();
    expect(http.expectOne('/api/atendimento/numeros/3/memoria').request.body).toEqual({ lembrar: false });
    fixture.destroy();
  });

  it('com a chave geral desligada a opção não aparece', async () => {
    const { el, fixture } = await abrirOpcao({ cliente_config: 'editar' }, { numero_id: 3, chave_ativa: false, lembrar: false });
    expect(el.querySelector('[data-lembrar]')).toBeNull();
    fixture.destroy();
  });
});
