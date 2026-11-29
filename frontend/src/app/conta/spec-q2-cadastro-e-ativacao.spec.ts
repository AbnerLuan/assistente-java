// Spec Q2 (cadastro e ativação): botão legível, passos com foco e rolagem, erro por campo, progresso único, campos, aceite único, horário por dias e faixas, tela do Google e tamanho mínimo
// do texto na entrada. API simulada; dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { MAXIMO_DE_FAIXAS, comDias, lerHorario, montarHorario } from '../shared/entrada/horario-de-atendimento';
import { AguardandoPage } from './aguardando.page';
import { AtivacaoPage } from './ativacao.page';
import { GooglePage } from './google.page';

const ACEITES = [
  { documento: 'contrato-de-servico', titulo: 'Contrato de serviço', versao: '1' },
  { documento: 'tratamento-de-dados', titulo: 'Acordo de tratamento de dados', versao: '2' },
  { documento: 'termo-do-teste', titulo: 'Termo do teste', versao: '1' },
  { documento: 'termo-de-risco-da-conexao', titulo: 'Termo de risco da conexão', versao: '1' },
];

const formulario = (estado: 'nenhum' | 'rascunho' | 'enviado' = 'nenhum', respostas = {}) => ({
  estado,
  versao_do_formulario: 1,
  enviado_em: null,
  atualizado_em: null,
  respostas,
  aceites_do_envio: ACEITES,
});

let http: HttpTestingController;

function preparar(): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  http.verify();
  localStorage.clear();
  history.replaceState(null, '', '/');
});

async function lerDoDisco(relativo: string): Promise<string> {
  const modFs = 'node:fs';
  const modPath = 'node:path';
  const fs = (await import(/* @vite-ignore */ modFs)) as { readFileSync(p: string, enc: string): string; existsSync(p: string): boolean };
  const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const achado = [path.resolve(cwd, relativo), path.resolve(cwd, 'frontend', relativo)].find((c) => fs.existsSync(c));
  if (!achado) throw new Error(`${relativo} não encontrado a partir de ${cwd}`);
  return fs.readFileSync(achado, 'utf8');
}

describe('CAQ2.1 a cor do botão principal', () => {
  @Component({
    selector: 'app-botoes-de-teste',
    template: `<div class="dr-tela"><a class="dr-botao" href="/x" data-link>Preencher o formulário</a><button class="dr-botao" type="button" data-botao>Criar conta</button></div>`,
  })
  class BotoesDeTeste {}

  it('a.dr-botao e button.dr-botao têm o texto da mesma cor (petróleo), nunca a do link', async () => {
    const tokens = await lerDoDisco('src/styles/dr/tokens.css');
    const dr = await lerDoDisco('src/styles/dr/dr.css');
    const estilo = document.createElement('style');
    estilo.textContent = tokens + '\n' + dr;
    document.head.appendChild(estilo);
    try {
      preparar();
      const f = TestBed.createComponent(BotoesDeTeste);
      f.detectChanges();
      const el = f.nativeElement as HTMLElement;
      const link = getComputedStyle(el.querySelector('[data-link]')!).color;
      const botao = getComputedStyle(el.querySelector('[data-botao]')!).color;
      expect(link).toBe(botao);
      expect(link).not.toContain('coral');
    } finally {
      estilo.remove();
    }
  });

  it('a regra do link com cara de botão existe no dr.css e fixa o texto em petróleo', async () => {
    preparar();
    const dr = await lerDoDisco('src/styles/dr/dr.css');
    expect(dr).toMatch(/\.dr-tela a\.dr-botao\s*\{\s*color:\s*var\(--dr-petroleo\);\s*\}/);
    expect(dr).toMatch(/\.dr-botao\s*\{[^}]*color:\s*var\(--dr-petroleo\);/);
  });
});

describe('Ativação (Q2)', () => {
  function abrir(estado: 'nenhum' | 'rascunho' | 'enviado' = 'nenhum', respostas = {}) {
    preparar();
    const f = TestBed.createComponent(AtivacaoPage);
    f.detectChanges();
    http.expectOne('/api/conta/ativacao').flush(formulario(estado, respostas));
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }
  const submeter = async (f: { nativeElement: HTMLElement; detectChanges(): void; whenStable(): Promise<unknown> }) => {
    f.nativeElement.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    await f.whenStable();
  };
  const digitar = (el: HTMLElement, campo: string, valor: string) => {
    const c = el.querySelector<HTMLInputElement>(`[data-campo="${campo}"]`)!;
    c.value = valor;
    c.dispatchEvent(new Event(c.tagName === 'SELECT' ? 'change' : 'input'));
  };
  const marcarDias = (el: HTMLElement, dias: number[], faixa = 0) => {
    for (const d of dias) {
      const caixa = el.querySelectorAll<HTMLElement>('[data-faixa]')[faixa].querySelector<HTMLInputElement>(`[data-dia="${d}"]`)!;
      caixa.checked = true;
      caixa.dispatchEvent(new Event('change'));
    }
  };
  const PASSO1 = { nome_da_clinica: 'Clínica Aurora', documento: '11222333000181', razao_social: 'Aurora Estética Ltda', cidade: 'Cidade de Teste' };

  it('CAQ2.2 ao trocar de passo: rola ao topo e o foco vai ao título do passo', async () => {
    const { f, el } = abrir('rascunho', PASSO1);
    const rolar = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
    await submeter(f);
    http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
    f.detectChanges();
    await f.whenStable();
    const titulo = el.querySelector<HTMLElement>('[data-titulo-do-passo]')!;
    expect(titulo.textContent).toContain('Atendimento');
    expect(rolar).toHaveBeenCalledWith(0, 0);
    expect(document.activeElement).toBe(titulo);
    // e ao voltar também
    el.querySelector<HTMLButtonElement>('[data-voltar]')!.click();
    f.detectChanges();
    await f.whenStable();
    expect(el.querySelector('[data-titulo-do-passo]')?.textContent).toContain('Seu negócio');
    expect(document.activeElement).toBe(el.querySelector('[data-titulo-do-passo]'));
    rolar.mockRestore();
  });

  it('CAQ2.3 passo vazio: cada campo diz o que falta, o foco vai ao primeiro e o aviso geral some ao corrigir', async () => {
    const { f, el } = abrir();
    await submeter(f);
    http.expectNone('/api/conta/ativacao');
    const mensagens = Array.from(el.querySelectorAll('[data-erro-campo]')).map((m) => m.textContent?.trim());
    expect(mensagens).toEqual(['Digite o nome do negócio.', 'Digite o CNPJ ou o CPF.', 'Digite a razão social.', 'Digite a cidade.']);
    expect(el.querySelector('[data-erro]')?.textContent).toContain('Corrija os campos marcados.');
    expect(document.activeElement).toBe(el.querySelector('[data-campo="nome_da_clinica"]'));
    digitar(el, 'nome_da_clinica', 'Clínica Aurora');
    digitar(el, 'documento', '11.222.333/0001-81');
    digitar(el, 'razao_social', 'Aurora Estética Ltda');
    f.detectChanges();
    expect(el.querySelector('[data-erro]')).not.toBeNull();
    digitar(el, 'cidade', 'Cidade de Teste');
    f.detectChanges();
    expect(el.querySelector('[data-erro]')).toBeNull();
    expect(el.querySelectorAll('[data-erro-campo]').length).toBe(0);
  });

  it('CAQ2.4 o formulário não mostra o quadro de três passos nem o "Falta pouco": só a barra "Passo X de 4" em 14 px', () => {
    const { el } = abrir();
    expect(el.querySelector('app-passos-do-cadastro')).toBeNull();
    expect(el.textContent?.toLowerCase()).not.toContain('falta pouco');
    expect(el.querySelector('[data-progresso]')?.textContent?.trim()).toBe('Passo 1 de 4');
    expect(el.querySelector('[data-progresso]')?.classList.contains('dr-nota')).toBe(true);
    const barra = el.querySelector('[role="progressbar"]')!;
    expect(barra.querySelectorAll('span').length).toBe(4);
    expect(barra.getAttribute('aria-valuenow')).toBe('1');
    expect(barra.getAttribute('aria-valuetext')).toBe('Passo 1 de 4');
  });

  it('C14 "Voltar" e "Continuar depois"; o "Sair" não está no formulário', () => {
    const { el } = abrir();
    expect(el.querySelector('[data-continuar-depois]')?.textContent).toContain('Continuar depois');
    expect(el.textContent).not.toMatch(/\bSair\b/);
    expect(el.textContent).not.toContain('Voltar para a tela de espera');
    expect(el.querySelector('[data-voltar]')).toBeNull();
  });

  it('C14 "Continuar depois" guarda o que foi escrito e leva à espera; sem nada escrito vai direto', () => {
    const { el } = abrir();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    el.querySelector<HTMLAnchorElement>('[data-continuar-depois]')!.click();
    http.expectNone('/api/conta/ativacao');
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');
    navegar.mockClear();
    digitar(el, 'nome_da_clinica', 'Clínica Aurora');
    el.querySelector<HTMLAnchorElement>('[data-continuar-depois]')!.click();
    const r = http.expectOne('/api/conta/ativacao');
    expect(r.request.body).toEqual({ respostas: { nicho: 'estetica', nome_da_clinica: 'Clínica Aurora' } });
    expect(navegar).not.toHaveBeenCalled();
    r.flush(formulario('rascunho'));
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');
  });

  it('CAN.3: o passo 1 diz "Nome do negócio" e, com mais de um segmento, o passo 2 pergunta "Segmento" (chaves intactas)', async () => {
    const { f, el } = abrir('rascunho', PASSO1);
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    expect(el.querySelector('label[for="campo-nome_da_clinica"]')?.textContent).toContain('Nome do negócio');
    expect(el.querySelector('[data-campo="nome_da_clinica"]')).not.toBeNull();
    (f.componentInstance as unknown as { nichos: string[] }).nichos = ['estetica', 'outro'];
    await submeter(f);
    http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
    f.detectChanges();
    expect(el.querySelector('label[for="campo-nicho"]')?.textContent).toContain('Segmento');
    expect(el.querySelector('[data-campo="nicho"]')).not.toBeNull();
    expect(el.textContent).not.toMatch(/clínica/i);
  });

  it('CAQ2.5 nicho único: "Segmento" não aparece; razão social é obrigatória, vem depois do documento e vai como escrita', async () => {
    const { f, el } = abrir('rascunho', PASSO1);
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const ordem = Array.from(el.querySelectorAll('[data-campo]')).map((c) => c.getAttribute('data-campo'));
    expect(ordem).toEqual(['nome_da_clinica', 'documento', 'razao_social', 'cidade']);
    expect(el.textContent).toContain('Digite só os números.');
    expect(el.textContent).toContain('Para CPF, use o seu nome completo.');
    expect(el.querySelector('label[for="campo-razao_social"]')?.textContent).not.toContain('(opcional)');
    await submeter(f);
    const r = http.expectOne('/api/conta/ativacao');
    expect(r.request.body.respostas.razao_social).toBe('Aurora Estética Ltda');
    r.flush(formulario('rascunho'));
    f.detectChanges();
    expect(el.querySelector('[data-campo="nicho"]')).toBeNull();
    expect(el.querySelector('label[for="campo-conversas_por_dia"]')?.textContent).toContain('Quantas pessoas novas chamam por dia, mais ou menos?');
    // o nicho continua indo escolhido
    marcarDias(el, [0, 1, 2, 3, 4]);
    digitar(el, 'whatsapp', '(11) 91234-5678');
    digitar(el, 'conversas_por_dia', '10_a_30');
    await submeter(f);
    const r2 = http.expectOne('/api/conta/ativacao');
    expect(r2.request.body.respostas.nicho).toBe('estetica');
    r2.flush(formulario('rascunho'));
    f.detectChanges();
    // serviços: exemplo dentro do campo e a frase
    const servicos = el.querySelector<HTMLTextAreaElement>('[data-campo="servicos_e_precos"]')!;
    expect(servicos.getAttribute('placeholder')).toContain('Limpeza de pele');
    expect(el.textContent).toContain('Pode ser do seu jeito; a gente organiza');
    digitar(el, 'servicos_e_precos', 'Limpeza de pele: R$ 150');
    await submeter(f);
    http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
    f.detectChanges();
    // último passo: aceita e envia
    (el.querySelector('[data-aceite] input') as HTMLInputElement).checked = true;
    el.querySelector('[data-aceite] input')!.dispatchEvent(new Event('change'));
    f.detectChanges();
    await submeter(f);
    const ultimo = http.expectOne('/api/conta/ativacao');
    expect(ultimo.request.body.respostas.razao_social).toBe('Aurora Estética Ltda');
    ultimo.flush(formulario('rascunho'));
    http.expectOne('/api/conta/ativacao/enviar').flush(formulario('enviado'));
  });

  it('CAQ2.6 uma caixa para os documentos, links em lista com uma linha cada; só envia aceito, com todos os documentos na versão vigente', async () => {
    const { f, el } = abrir('rascunho', {
      ...PASSO1,
      whatsapp: '5511912345678',
      horario_de_atendimento: 'Segunda a sexta, das 9h às 18h',
      conversas_por_dia: '10_a_30',
      servicos_e_precos: 'Limpeza de pele',
    });
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    for (let i = 0; i < 3; i++) {
      await submeter(f);
      http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
      f.detectChanges();
    }
    expect(el.querySelector('[data-progresso]')?.textContent?.trim()).toBe('Passo 4 de 4');
    expect(el.querySelectorAll('[data-aceite] input[type=checkbox]').length).toBe(1);
    const itens = el.querySelectorAll('[data-documentos] li');
    expect(itens.length).toBe(4);
    itens.forEach((li) => {
      expect(li.querySelector('a')).not.toBeNull();
      expect(li.querySelector('.ativacao__resumo')?.textContent?.trim().length).toBeGreaterThan(10);
    });
    expect(el.querySelector('[data-documento="tratamento-de-dados"] a')?.getAttribute('href')).toBe('/termos/tratamento-de-dados/2');
    await submeter(f);
    http.expectNone('/api/conta/ativacao');
    expect(el.querySelector('[data-erro]')?.textContent).toContain('Aceite todos os documentos');
    expect(document.activeElement).toBe(el.querySelector('#ativacao-aceite'));
    const caixa = el.querySelector<HTMLInputElement>('#ativacao-aceite')!;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change'));
    f.detectChanges();
    await submeter(f);
    http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
    const envio = http.expectOne('/api/conta/ativacao/enviar');
    expect(envio.request.body).toEqual({ aceites: ACEITES.map((a) => ({ documento: a.documento, versao: a.versao })) });
    envio.flush(formulario('enviado'));
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');
  });

  it('C14 "Continuar depois" não manda campo com formato errado e, se o servidor recusar, a pessoa fica na tela com o erro', () => {
    const { el } = abrir();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    digitar(el, 'nome_da_clinica', 'Clínica Aurora');
    digitar(el, 'documento', '1122');
    el.querySelector<HTMLAnchorElement>('[data-continuar-depois]')!.click();
    const r = http.expectOne('/api/conta/ativacao');
    expect(r.request.body.respostas.documento).toBeUndefined();
    expect(r.request.body.respostas.nome_da_clinica).toBe('Clínica Aurora');
    r.flush({ detail: [{ loc: ['body', 'respostas', 'cidade'], msg: 'Value error, inválido' }] }, { status: 422, statusText: 'Unprocessable Entity' });
    expect(navegar).not.toHaveBeenCalled();
    expect(document.body.contains(el)).toBe(true);
  });

  it('C12 faixa vazia adicionada não apaga o horário salvo no "Continuar depois"', async () => {
    const { f, el } = abrir('rascunho', { ...PASSO1, whatsapp: '5511912345678', conversas_por_dia: '10_a_30', horario_de_atendimento: 'Segunda a sexta, das 9h às 18h' });
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    await submeter(f);
    http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-adicionar-faixa]')!.click();
    f.detectChanges();
    // a faixa nova (sábado) é completa; desmarca o sábado para ficar vazia
    const sabado = el.querySelectorAll<HTMLElement>('[data-faixa]')[1].querySelector<HTMLInputElement>('[data-dia="5"]')!;
    sabado.checked = false;
    sabado.dispatchEvent(new Event('change'));
    el.querySelector<HTMLAnchorElement>('[data-continuar-depois]')!.click();
    const r = http.expectOne('/api/conta/ativacao');
    expect(r.request.body.respostas.horario_de_atendimento).toBe('Segunda a sexta, das 9h às 18h');
    r.flush(formulario('rascunho'));
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');
  });

  it('acessibilidade: cada campo liga à dica e ao erro; o horário tem aria-invalid e rótulos por faixa', async () => {
    const { f, el } = abrir();
    expect(el.querySelector('[data-campo="documento"]')?.getAttribute('aria-describedby')).toBe('dica-documento');
    expect(el.querySelector('#dica-documento')?.textContent).toContain('Digite só os números');
    await submeter(f);
    const nome = el.querySelector('[data-campo="nome_da_clinica"]')!;
    expect(nome.getAttribute('aria-invalid')).toBe('true');
    expect(nome.getAttribute('aria-describedby')).toBe('erro-nome_da_clinica');
    expect(el.querySelector('#erro-nome_da_clinica')?.textContent).toContain('Digite o nome do negócio');
    expect(el.querySelector('[data-campo="documento"]')?.getAttribute('aria-describedby')).toBe('erro-documento');
    // horário
    digitar(el, 'nome_da_clinica', 'A');
    digitar(el, 'documento', '11.222.333/0001-81');
    digitar(el, 'razao_social', 'B');
    digitar(el, 'cidade', 'C');
    await submeter(f);
    http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
    f.detectChanges();
    await submeter(f);
    const grupo = el.querySelector('[data-horario]')!;
    expect(grupo.getAttribute('aria-invalid')).toBe('true');
    expect(grupo.getAttribute('aria-describedby')).toBe('erro-horario_de_atendimento');
    expect(el.querySelector('[data-de="0"]')?.getAttribute('aria-invalid')).toBe('true');
    el.querySelector<HTMLButtonElement>('[data-adicionar-faixa]')!.click();
    f.detectChanges();
    expect(el.querySelector('[data-de="1"]')?.getAttribute('aria-label')).toBe('Abre às (faixa 2)');
    expect(el.querySelector('[data-ate="1"]')?.getAttribute('aria-label')).toBe('Fecha às (faixa 2)');
  });

  describe('C12 horário por dias e faixas (o texto gravado e o contrato seguem os mesmos)', () => {
    it('monta e lê de volta o texto', () => {
      const faixas = [comDias([0, 1, 2, 3, 4], '09:00', '18:00'), comDias([5], '09:00', '13:30')];
      const texto = montarHorario(faixas);
      expect(texto).toBe('Segunda a sexta, das 9h às 18h; sábado, das 9h às 13h30');
      expect(lerHorario(texto)).toEqual(faixas);
      expect(montarHorario([comDias([0, 2, 4])])).toBe('Segunda, quarta, sexta, das 9h às 18h');
      expect(lerHorario('Segunda, quarta, sexta, das 9h às 18h')).toEqual([comDias([0, 2, 4])]);
      expect(montarHorario([comDias([5, 6], '08:00', '12:00')])).toBe('Sábado e domingo, das 8h às 12h');
      expect(lerHorario('Sábado e domingo, das 8h às 12h')).toEqual([comDias([5, 6], '08:00', '12:00')]);
    });
    it('faixa incompleta ou invertida não vira texto; texto de outro jeito não é lido', () => {
      expect(montarHorario([])).toBe('');
      expect(montarHorario([comDias([])])).toBe('');
      expect(montarHorario([comDias([0], '18:00', '09:00')])).toBe('');
      expect(lerHorario('Seg a sex, 9h às 18h')).toBeNull();
      expect(lerHorario('Todo dia')).toBeNull();
    });
    it('a tela grava o texto montado (nada novo no contrato) e limita as faixas', async () => {
      const { f, el } = abrir('rascunho', { ...PASSO1, whatsapp: '5511912345678', conversas_por_dia: '10_a_30' });
      await submeter(f);
      http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
      f.detectChanges();
      // sem dia marcado: o campo diz o que falta
      await submeter(f);
      http.expectNone('/api/conta/ativacao');
      expect(el.querySelector('[data-erro-campo]')?.textContent).toContain('Marque os dias');
      marcarDias(el, [0, 1, 2, 3, 4]);
      el.querySelector<HTMLButtonElement>('[data-adicionar-faixa]')!.click();
      f.detectChanges();
      expect(el.querySelectorAll('[data-faixa]').length).toBe(2);
      const ate = el.querySelector<HTMLInputElement>('[data-ate="1"]')!;
      ate.value = '12:00';
      ate.dispatchEvent(new Event('input'));
      await submeter(f);
      const r = http.expectOne('/api/conta/ativacao');
      expect(r.request.body.respostas.horario_de_atendimento).toBe('Segunda a sexta, das 9h às 18h; sábado, das 9h às 12h');
      r.flush(formulario('rascunho'));
      f.detectChanges();
      expect(MAXIMO_DE_FAIXAS).toBe(4);
    });
    it('hora de fechar antes da de abrir é erro no campo', async () => {
      const { f, el } = abrir('rascunho', { ...PASSO1, whatsapp: '5511912345678', conversas_por_dia: '10_a_30' });
      await submeter(f);
      http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
      f.detectChanges();
      marcarDias(el, [0]);
      const ate = el.querySelector<HTMLInputElement>('[data-ate="0"]')!;
      ate.value = '08:00';
      ate.dispatchEvent(new Event('input'));
      await submeter(f);
      http.expectNone('/api/conta/ativacao');
      expect(el.querySelector('[data-erro-campo]')?.textContent).toContain('depois da de abrir');
    });
    it('um rascunho escrito de outro jeito aparece como texto livre e deixa escolher pelos dias', async () => {
      const { f, el } = abrir('rascunho', { ...PASSO1, whatsapp: '5511912345678', conversas_por_dia: '10_a_30', horario_de_atendimento: 'Seg a sex, 9h às 18h' });
      await submeter(f);
      http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
      f.detectChanges();
      expect(el.querySelector<HTMLTextAreaElement>('[data-campo="horario_de_atendimento"]')?.value).toBe('Seg a sex, 9h às 18h');
      el.querySelector<HTMLButtonElement>('[data-horario-escolher]')!.click();
      f.detectChanges();
      expect(el.querySelector('[data-horario]')).not.toBeNull();
    });
    it('um rascunho montado pela tela volta com os dias marcados', async () => {
      const { f, el } = abrir('rascunho', { ...PASSO1, whatsapp: '5511912345678', conversas_por_dia: '10_a_30', horario_de_atendimento: 'Segunda a sexta, das 9h às 18h' });
      await submeter(f);
      http.expectOne('/api/conta/ativacao').flush(formulario('rascunho'));
      f.detectChanges();
      const marcados = Array.from(el.querySelectorAll<HTMLInputElement>('[data-dia]')).filter((c) => c.checked).map((c) => c.getAttribute('data-dia'));
      expect(marcados).toEqual(['0', '1', '2', '3', '4']);
    });
  });
});

describe('Espera (Q2)', () => {
  function abrir(formulario: 'nenhum' | 'rascunho' | 'enviado') {
    preparar();
    const f = TestBed.createComponent(AguardandoPage);
    f.detectChanges();
    http.expectOne('/api/conta/situacao').flush({ situacao: 'pendente', formulario, aceites_pendentes: [], suporte: { email: 'contato@deuretorno.com.br', whatsapp: '5511999990000' } });
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('CAQ2.4 uma só indicação de progresso: o quadro, com ✓ no feito e "Agora" no atual; sem as linhas de situação', () => {
    for (const estado of ['nenhum', 'enviado'] as const) {
      TestBed.resetTestingModule();
      const el = abrir(estado);
      expect(el.querySelectorAll('app-passos-do-cadastro').length).toBe(1);
      expect(el.querySelector('[data-etapas]')).toBeNull();
      expect(el.querySelector('[data-etapa]')).toBeNull();
      expect(el.textContent).not.toContain('Aprovação da equipe:');
      expect(el.textContent).not.toContain('Formulário de ativação:');
      const itens = el.querySelectorAll('app-passos-do-cadastro li');
      expect(itens[0].textContent).toContain('✓');
      expect(itens[0].textContent).toContain('Conta criada');
      expect(itens[0].textContent).not.toContain('Confirme seu e-mail');
      const atual = estado === 'enviado' ? 2 : 1;
      expect(itens[atual].textContent).toContain('Agora');
      expect(itens[atual].getAttribute('aria-current')).toBe('step');
      expect(el.querySelectorAll('.passos__agora').length).toBe(1);
      if (estado === 'enviado') expect(itens[1].textContent).toContain('✓');
      http.verify();
    }
  });

  it('C16 e C17 enviado: prazo e "deixe pronto" logo abaixo do título e o contato em uma linha', () => {
    const el = abrir('enviado');
    expect(el.querySelector('h1')?.textContent).toContain('Recebemos o seu cadastro');
    const filhos = Array.from(el.querySelectorAll('.dr-cabecalho, [data-proximos-passos], app-passos-do-cadastro, [data-suporte]'));
    expect(filhos[0].classList.contains('dr-cabecalho')).toBe(true);
    expect(filhos[1].hasAttribute('data-proximos-passos')).toBe(true);
    expect(el.querySelector('[data-prazo]')?.classList.contains('espera__texto')).toBe(true);
    const suporte = el.querySelector('[data-suporte]')!;
    expect(suporte.textContent?.replace(/\s+/g, ' ').trim()).toBe('Fale com a gente pelo WhatsApp ou por e-mail.');
    expect(suporte.querySelector('[data-suporte-whatsapp]')?.getAttribute('href')).toBe('https://wa.me/5511999990000');
  });

  it('C1 "Preencher o formulário" é um a.dr-botao (a cor vem da regra de a.dr-botao)', () => {
    const el = abrir('nenhum');
    const botao = el.querySelector('[data-preencher]')!;
    expect(botao.tagName).toBe('A');
    expect(botao.classList.contains('dr-botao')).toBe(true);
    expect(botao.closest('.dr-tela')).not.toBeNull();
  });
});

describe('Tela do aceite pelo Google (Q2, C5)', () => {
  function abrir(corpo: Record<string, unknown>) {
    history.replaceState(null, '', '/admin/conta/google#c=' + 'C'.repeat(43));
    preparar();
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const f = TestBed.createComponent(GooglePage);
    f.detectChanges();
    http.expectOne('/api/conta/google/trocar').flush({ detail: 'aceite_pendente', ...corpo }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }
  const DOCS = [{ documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '1' }];

  it('"Quase lá, {nome}", o e-mail da conta Google e "Para criar a conta, leia e aceite:"', () => {
    const el = abrir({ documentos: DOCS, nome: 'abner santos', email: 'abner@exemplo.test' });
    expect(el.querySelector('h1')?.textContent?.trim()).toBe('Quase lá, Abner');
    expect(el.querySelector('[data-conta-google]')?.textContent?.trim()).toBe('abner@exemplo.test');
    expect(el.querySelector('.dr-subtitulo')?.textContent?.trim()).toBe('Para criar a conta, leia e aceite:');
  });

  it('sem nome nem e-mail do servidor: só "Quase lá"', () => {
    const el = abrir({ documentos: DOCS });
    expect(el.querySelector('h1')?.textContent?.trim()).toBe('Quase lá');
    expect(el.querySelector('[data-conta-google]')).toBeNull();
  });
});

describe('CAQ2.7 nenhum texto da entrada abaixo de 14 px', () => {
  const ARQUIVOS = [
    'src/styles/dr/dr.css',
    'src/app/shared/entrada/moldura-de-entrada.css',
    'src/app/shared/entrada/passos-do-cadastro.css',
    'src/app/shared/entrada/conversa-de-exemplo.css',
    'src/app/shared/entrada/tela-entrada.css',
    'src/app/login/login.page.css',
    'src/app/shared/entrada/moldura-de-entrada.ts',
    'src/app/shared/entrada/passos-do-cadastro.ts',
    'src/app/conta/aguardando.page.ts',
    'src/app/conta/ativacao.page.ts',
    'src/app/conta/google.page.ts',
    'src/app/conta/cadastro.page.ts',
    'src/app/conta/verificar.page.ts',
    'src/app/conta/senha-da-conta.page.ts',
    'src/app/login/login.page.ts',
  ];

  it('nenhum font-size da entrada usa token ou valor menor que 14 px', async () => {
    const tokens = await lerDoDisco('src/styles/dr/tokens.css');
    const pequenos = Array.from(tokens.matchAll(/--(dr-tx-\d+):\s*(\d+)px/g)).filter((m) => Number(m[2]) < 14).map((m) => m[1]);
    for (const arquivo of ARQUIVOS) {
      const texto = await lerDoDisco(arquivo);
      for (const m of texto.matchAll(/font-size:\s*([^;}]+)[;}]/g)) {
        const valor = m[1].trim();
        const px = /^(\d+(?:\.\d+)?)px$/.exec(valor);
        if (px) expect(Number(px[1]), `${arquivo}: ${valor}`).toBeGreaterThanOrEqual(14);
        for (const t of pequenos) expect(valor, `${arquivo}: ${valor}`).not.toContain(`var(--${t})`);
        const rem = /^(\d*\.?\d+)rem$/.exec(valor);
        if (rem) expect(Number(rem[1]) * 16, `${arquivo}: ${valor}`).toBeGreaterThanOrEqual(14);
      }
    }
  });
});
