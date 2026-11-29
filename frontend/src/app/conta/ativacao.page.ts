import { ChangeDetectionStrategy, Component, DOCUMENT, ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { CampoDoFormulario, FormularioDeAtivacao, RespostasDoFormulario } from '../core/api';
import { mascararCelular, erroDoCelular } from '../shared/documento/celular';
import { erroDoDocumento, mascararDocumento } from '../shared/documento/documento';
import {
  ABREVIACOES_DOS_DIAS,
  FaixaDeHorario,
  MAXIMO_DE_FAIXAS,
  NOMES_DOS_DIAS,
  comDias,
  erroDaFaixa,
  faixaVazia,
  lerHorario,
  montarHorario,
} from '../shared/entrada/horario-de-atendimento';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { mensagemErro } from '../shared/erro';
import { ContaService } from './conta.service';

type TipoDeCampo = 'texto' | 'celular' | 'documento' | 'area' | 'faixa' | 'nicho' | 'horario';

interface CampoDaTela {
  nome: CampoDoFormulario;
  rotulo: string;
  tipo: TipoDeCampo;
  obrigatorio: boolean;
  ajuda?: string;
  exemplo?: string;
  /** O que a mensagem diz quando o campo obrigatório fica vazio */
  vazio?: string;
}

interface Passo {
  titulo: string;
  campos: CampoDaTela[];
}

// Os tipos de clínica que o produto atende hoje: com um só, a pergunta não aparece e a resposta vai escolhida (Spec Q2, C10)
const NICHOS = ['estetica'];

// Spec C, C3 (D9): o formulário de ativação em passos, pensado para o celular (uma coluna, um assunto por vez, o rascunho salvo a cada passo). O último passo pede o aceite dos
// documentos e envia: depois de enviado só a equipe muda, e a pessoa fica na tela de espera. Spec Q2: erro por campo com foco, barra "Passo X de 4", horário por dias e faixas e um aceite só.
const PASSOS: Passo[] = [
  {
    titulo: 'Sua clínica',
    campos: [
      { nome: 'nome_da_clinica', rotulo: 'Nome da clínica', tipo: 'texto', obrigatorio: true, vazio: 'Digite o nome da clínica.' },
      { nome: 'documento', rotulo: 'CNPJ ou CPF', tipo: 'documento', obrigatorio: true, ajuda: 'Digite só os números.', vazio: 'Digite o CNPJ ou o CPF.' },
      { nome: 'razao_social', rotulo: 'Razão social', tipo: 'texto', obrigatorio: true, ajuda: 'Para CPF, use o seu nome completo.', vazio: 'Digite a razão social.' },
      { nome: 'cidade', rotulo: 'Cidade', tipo: 'texto', obrigatorio: true, vazio: 'Digite a cidade.' },
    ],
  },
  {
    titulo: 'Atendimento',
    campos: [
      { nome: 'nicho', rotulo: 'Tipo de clínica', tipo: 'nicho', obrigatorio: true },
      { nome: 'whatsapp', rotulo: 'WhatsApp que será conectado', tipo: 'celular', obrigatorio: true, ajuda: 'Com DDD e o 9. É o número que o Deu Retorno vai atender.', vazio: 'Digite o WhatsApp da clínica.' },
      { nome: 'horario_de_atendimento', rotulo: 'Horário de atendimento', tipo: 'horario', obrigatorio: true, vazio: 'Marque os dias e escolha o horário.' },
      { nome: 'conversas_por_dia', rotulo: 'Quantas pessoas novas chamam por dia, mais ou menos?', tipo: 'faixa', obrigatorio: true, vazio: 'Escolha uma opção.' },
    ],
  },
  {
    titulo: 'Serviços',
    campos: [
      {
        nome: 'servicos_e_precos',
        rotulo: 'Serviços e preços',
        tipo: 'area',
        obrigatorio: true,
        exemplo: 'Limpeza de pele: R$ 150\nDepilação a laser: a partir de R$ 90 por sessão\nNão divulgamos preço no WhatsApp: a equipe passa o valor na avaliação',
        ajuda: 'Pode ser do seu jeito; a gente organiza. Se preferir não divulgar preço no WhatsApp, diga qual é a política.',
        vazio: 'Conte os serviços da clínica.',
      },
      { nome: 'perguntas_frequentes', rotulo: 'Perguntas que os clientes mais fazem', tipo: 'area', obrigatorio: false },
      { nome: 'como_conheceu', rotulo: 'Como conheceu o Deu Retorno?', tipo: 'texto', obrigatorio: false },
    ],
  },
];

const FAIXAS: { valor: string; rotulo: string }[] = [
  { valor: 'menos_de_10', rotulo: 'Menos de 10' },
  { valor: '10_a_30', rotulo: 'De 10 a 30' },
  { valor: '31_a_100', rotulo: 'De 31 a 100' },
  { valor: 'mais_de_100', rotulo: 'Mais de 100' },
];

// Uma linha em português claro sobre cada documento do aceite (Spec Q2, C15). O texto vem do dono; o que não está aqui aparece só com o link.
const RESUMO_DOS_DOCUMENTOS: Record<string, string> = {
  'contrato-de-servico': 'As regras do serviço, do teste de 30 dias e da cobrança.',
  'tratamento-de-dados': 'Como o Deu Retorno cuida dos dados dos seus clientes, de acordo com a lei de proteção de dados.',
  'termo-do-teste': 'O que vale durante o teste de 30 dias.',
  'termo-de-risco-da-conexao': 'O WhatsApp pode bloquear um número ligado a um serviço como este, e o risco é seu.',
};

@Component({
  selector: 'app-ativacao-page',
  imports: [MolduraDeEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .ativacao__acoes {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-3);
    }
    .ativacao__barra {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      gap: var(--dr-esp-1);
    }
    .ativacao__segmento {
      height: 6px;
      border-radius: var(--dr-raio-pilula);
      background: var(--dr-areia-200);
    }
    .ativacao__segmento--cheio {
      background: var(--dr-petroleo);
    }
    .ativacao__progresso {
      margin: var(--dr-esp-2) 0 0;
    }
    .ativacao__titulo {
      display: block;
      margin: var(--dr-esp-3) 0 0;
    }
    .ativacao__titulo:focus {
      outline: none;
    }
    .ativacao__documentos {
      margin: 0;
      padding: 0;
      list-style: none;
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-3);
    }
    .ativacao__documento {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-fio);
      font-size: var(--dr-tx-14);
      line-height: var(--dr-lh-20);
    }
    .ativacao__resumo {
      color: var(--dr-cinza-petroleo);
    }
    .ativacao__aceite {
      display: flex;
      align-items: center;
      gap: var(--dr-esp-3);
      min-height: 44px;
      font-size: var(--dr-tx-14);
      line-height: var(--dr-lh-20);
      color: var(--dr-petroleo);
    }
    .ativacao__aceite input {
      flex: none;
      width: 20px;
      height: 20px;
      margin: 0;
      accent-color: var(--dr-petroleo);
    }
    .horario {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-3);
    }
    .horario__faixa {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-3);
      padding: var(--dr-esp-3);
      background: var(--dr-branco);
      border: var(--dr-traco-campo);
      border-radius: var(--dr-raio-campo);
    }
    .horario__dias {
      display: flex;
      flex-wrap: wrap;
      gap: var(--dr-esp-1);
    }
    .horario__dia {
      position: relative;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: 44px;
      min-height: 44px;
      box-sizing: border-box;
      font-size: var(--dr-tx-14);
      font-weight: var(--dr-peso-semi);
      color: var(--dr-petroleo);
      background: var(--dr-branco);
      border: var(--dr-traco-campo);
      border-radius: var(--dr-raio-campo);
      cursor: pointer;
    }
    .horario__dia input {
      position: absolute;
      inset: 0;
      width: 100%;
      height: 100%;
      margin: 0;
      opacity: 0;
      cursor: pointer;
    }
    .horario__dia:has(input:checked) {
      background: var(--dr-petroleo);
      color: var(--dr-branco);
    }
    .horario__dia:has(input:focus-visible) {
      outline: var(--dr-contorno-foco);
      outline-offset: var(--dr-foco-afastamento);
    }
    .horario__horas {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--dr-esp-3);
    }
    .horario__hora {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-rotulo);
    }
  `,
  template: `
    <app-moldura-de-entrada>
      <div class="dr-cabecalho">
        <h1 class="dr-titulo">Ativar a conta</h1>
        <p class="dr-subtitulo">Conte um pouco sobre a clínica. Leva poucos minutos e você pode continuar depois.</p>
      </div>
      @if (carregando()) {
        <p class="dr-nota" role="status" aria-busy="true">Carregando</p>
      } @else if (erroCarga(); as mensagem) {
        <div class="dr-form" role="alert" data-erro-carga>
          <p class="dr-aviso dr-aviso--erro">Não conseguimos abrir o formulário. {{ mensagem }}</p>
          <button class="dr-botao dr-botao--contorno" type="button" (click)="carregar()">Tentar de novo</button>
        </div>
      } @else {
        <div>
          <div class="ativacao__barra" data-barra role="progressbar" aria-label="Andamento do formulário" aria-valuemin="1" [attr.aria-valuemax]="total" [attr.aria-valuenow]="passo() + 1" [attr.aria-valuetext]="textoDoPasso()">
            @for (n of segmentos; track n) {
              <span class="ativacao__segmento" [class.ativacao__segmento--cheio]="n <= passo() + 1"></span>
            }
          </div>
          <p class="dr-nota ativacao__progresso" data-progresso>{{ textoDoPasso() }}</p>
          <h2 class="dr-campo__rotulo ativacao__titulo" id="ativacao-passo" tabindex="-1" data-titulo-do-passo>{{ titulo() }}</h2>
        </div>
        <form class="dr-form" novalidate (submit)="$event.preventDefault(); continuar()">
          @if (erro(); as mensagem) {
            <p class="dr-aviso dr-aviso--erro" role="alert" data-erro>{{ mensagem }}</p>
          } @else if (tentou() && !noPassoDosTermos() && temCampoInvalido()) {
            <p class="dr-aviso dr-aviso--erro" role="alert" data-erro>Corrija os campos marcados.</p>
          }
          @if (noPassoDosTermos()) {
            <p class="dr-nota">Para enviar, leia os documentos abaixo e aceite.</p>
            <ul class="ativacao__documentos" data-documentos>
              @for (t of aceitesDoEnvio(); track t.documento) {
                <li class="ativacao__documento" [attr.data-documento]="t.documento">
                  <a [routerLink]="['/termos', t.documento, t.versao]" target="_blank" rel="noopener">{{ t.titulo }}</a>
                  @if (resumo(t.documento); as texto) {
                    <span class="ativacao__resumo">{{ texto }}</span>
                  }
                </li>
              }
            </ul>
            <label class="ativacao__aceite" data-aceite>
              <input id="ativacao-aceite" type="checkbox" [checked]="aceitouTudo()" (change)="aceitouTudo.set(marcado($event))" />
              <span>Li e aceito os documentos acima</span>
            </label>
          } @else {
            @for (c of camposDoPasso(); track c.nome) {
              @if (c.tipo !== 'nicho' || nichos.length > 1) {
                <div class="dr-campo" [class.dr-campo--invalido]="invalido(c)">
                  @if (c.tipo === 'horario') {
                    <span class="dr-campo__rotulo" id="rotulo-horario">{{ c.rotulo }}</span>
                  } @else {
                    <label class="dr-campo__rotulo" [for]="'campo-' + c.nome">{{ c.rotulo }}{{ c.obrigatorio ? '' : ' (opcional)' }}</label>
                  }
                  @switch (c.tipo) {
                    @case ('area') {
                      <textarea class="dr-campo__controle dr-campo__controle--area" rows="4" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" [attr.placeholder]="c.exemplo ?? null" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" [value]="valor(c.nome)" (input)="digitar(c.nome, valorDe($event))"></textarea>
                    }
                    @case ('faixa') {
                      <select class="dr-campo__controle" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" (change)="digitar(c.nome, valorDe($event))">
                        <option value="" [selected]="!valor(c.nome)">Escolha</option>
                        @for (f of faixas; track f.valor) {
                          <option [value]="f.valor" [selected]="valor(c.nome) === f.valor">{{ f.rotulo }}</option>
                        }
                      </select>
                    }
                    @case ('nicho') {
                      <select class="dr-campo__controle" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" (change)="digitar(c.nome, valorDe($event))">
                        <option value="estetica" [selected]="valor(c.nome) !== 'outro'">Estética</option>
                      </select>
                    }
                    @case ('celular') {
                      <input class="dr-campo__controle" type="tel" inputmode="tel" autocomplete="tel-national" maxlength="20" placeholder="(11) 91234-5678" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" [value]="valor(c.nome)" (input)="digitarMascarado(c, $event)" (blur)="tocar(c.nome)" />
                    }
                    @case ('documento') {
                      <input class="dr-campo__controle" type="text" inputmode="text" autocapitalize="characters" autocomplete="off" spellcheck="false" maxlength="18" placeholder="CPF ou CNPJ" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" [value]="valor(c.nome)" (input)="digitarMascarado(c, $event)" (blur)="tocar(c.nome)" />
                    }
                    @case ('horario') {
                      @if (horarioLivre()) {
                        <textarea class="dr-campo__controle dr-campo__controle--area" rows="3" maxlength="300" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" aria-labelledby="rotulo-horario" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" [value]="valor(c.nome)" (input)="digitar(c.nome, valorDe($event))"></textarea>
                        <button class="dr-botao dr-botao--contorno" type="button" data-horario-escolher (click)="escolherHorario()">Escolher os dias e as horas</button>
                      } @else {
                        <div class="horario" role="group" aria-labelledby="rotulo-horario" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" data-horario>
                          @for (faixa of horario(); track $index; let i = $index) {
                            <div class="horario__faixa" data-faixa>
                              <div class="horario__dias" role="group" [attr.aria-label]="'Dias do horário ' + (i + 1)">
                                @for (abreviacao of abreviacoes; track abreviacao; let d = $index) {
                                  <label class="horario__dia">
                                    <input type="checkbox" [attr.data-dia]="d" [attr.aria-label]="nomes[d]" [checked]="faixa.dias[d]" (change)="marcarDia(i, d, marcado($event))" />
                                    <span aria-hidden="true">{{ abreviacao }}</span>
                                  </label>
                                }
                              </div>
                              <div class="horario__horas">
                                <label class="horario__hora dr-campo__rotulo">
                                  Abre às
                                  <input class="dr-campo__controle" type="time" [attr.data-de]="i" [attr.aria-label]="'Abre às (faixa ' + (i + 1) + ')'" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" [value]="faixa.de" (input)="mudarHora(i, 'de', valorDe($event))" />
                                </label>
                                <label class="horario__hora dr-campo__rotulo">
                                  Fecha às
                                  <input class="dr-campo__controle" type="time" [attr.data-ate]="i" [attr.aria-label]="'Fecha às (faixa ' + (i + 1) + ')'" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" [value]="faixa.ate" (input)="mudarHora(i, 'ate', valorDe($event))" />
                                </label>
                              </div>
                              @if (horario().length > 1) {
                                <button class="dr-botao dr-botao--contorno" type="button" data-remover-faixa (click)="removerFaixa(i)">Tirar este horário</button>
                              }
                            </div>
                          }
                          @if (horario().length < maximoDeFaixas) {
                            <button class="dr-botao dr-botao--contorno" type="button" data-adicionar-faixa (click)="adicionarFaixa()">Adicionar outro horário (por exemplo, sábado)</button>
                          }
                        </div>
                      }
                    }
                    @default {
                      <input class="dr-campo__controle" maxlength="150" autocomplete="off" [id]="'campo-' + c.nome" [attr.data-campo]="c.nome" [attr.aria-invalid]="invalido(c) ? 'true' : null" [attr.aria-describedby]="descricao(c)" [value]="valor(c.nome)" (input)="digitar(c.nome, valorDe($event))" />
                    }
                  }
                  @if (mensagemDoCampo(c); as texto) {
                    <p class="dr-campo__erro" [id]="'erro-' + c.nome" data-erro-campo>{{ texto }}</p>
                  } @else if (c.ajuda) {
                    <p class="dr-campo__dica" [id]="'dica-' + c.nome">{{ c.ajuda }}</p>
                  }
                </div>
              }
            }
          }
          <div class="ativacao__acoes">
            <button class="dr-botao" type="submit" data-continuar [disabled]="salvando()" [attr.aria-busy]="salvando() ? 'true' : null">
              {{ salvando() ? 'Salvando…' : noPassoDosTermos() ? 'Enviar para aprovação' : 'Continuar' }}
            </button>
            @if (passo() > 0) {
              <button class="dr-botao dr-botao--contorno" type="button" data-voltar [disabled]="salvando()" (click)="voltar()">Voltar</button>
            }
            <a class="dr-link-alvo" href="/conta/aguardando" data-continuar-depois (click)="continuarDepois($event)">Continuar depois</a>
          </div>
        </form>
      }
    </app-moldura-de-entrada>
  `,
})
export class AtivacaoPage {
  private readonly servico = inject(ContaService);
  private readonly router = inject(Router);
  private readonly injetor = inject(Injector);
  private readonly raiz = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly documento = inject(DOCUMENT);

  protected readonly faixas = FAIXAS;
  protected readonly nichos = NICHOS;
  protected readonly abreviacoes = ABREVIACOES_DOS_DIAS;
  protected readonly nomes = NOMES_DOS_DIAS;
  protected readonly maximoDeFaixas = MAXIMO_DE_FAIXAS;
  // Os passos de campos mais o passo dos documentos
  protected readonly total = PASSOS.length + 1;
  protected readonly segmentos = Array.from({ length: PASSOS.length + 1 }, (_, i) => i + 1);
  protected readonly passo = signal(0);
  protected readonly respostas = signal<RespostasDoFormulario>({ nicho: 'estetica' });
  protected readonly aceitesDoEnvio = signal<FormularioDeAtivacao['aceites_do_envio']>([]);
  // Uma caixa só para os documentos do envio: marcar aceita todos, na versão vigente que a API listou
  protected readonly aceitouTudo = signal(false);
  protected readonly horario = signal<FaixaDeHorario[]>([faixaVazia()]);
  // O rascunho escrito de outro jeito fica no texto livre até a pessoa escolher os dias e as horas
  protected readonly horarioLivre = signal(false);
  // O horário que veio do servidor: fica no rascunho se nenhuma faixa estiver completa
  private horarioSalvo = '';
  protected readonly carregando = signal(true);
  protected readonly erroCarga = signal<string | null>(null);
  protected readonly salvando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly tentou = signal(false);
  private readonly tocados = signal<Set<string>>(new Set());

  protected readonly noPassoDosTermos = computed(() => this.passo() >= PASSOS.length);
  protected readonly camposDoPasso = computed(() => PASSOS[this.passo()]?.campos ?? []);
  protected readonly titulo = computed(() => (this.noPassoDosTermos() ? 'Documentos' : PASSOS[this.passo()].titulo));
  protected readonly textoDoPasso = computed(() => `Passo ${this.passo() + 1} de ${this.total}`);
  protected readonly temCampoInvalido = computed(() => this.camposDoPasso().some((c) => this.invalido(c)));

  constructor() {
    this.carregar();
  }

  protected carregar(): void {
    this.carregando.set(true);
    this.erroCarga.set(null);
    this.servico.ativacao().subscribe({
      next: (f) => {
        if (f.estado === 'enviado') {
          void this.router.navigateByUrl('/conta/aguardando');
          return;
        }
        // O servidor guarda o celular como 55 + 11 dígitos e o documento sem pontuação: o rascunho volta com a máscara, para a edição partir do número da pessoa
        const r: RespostasDoFormulario = { nicho: 'estetica', ...f.respostas };
        if (r.whatsapp) r.whatsapp = mascararCelular(r.whatsapp);
        if (r.documento) r.documento = mascararDocumento(r.documento);
        this.respostas.set(r);
        const escrito = r.horario_de_atendimento?.trim();
        this.horarioSalvo = escrito ?? '';
        if (escrito) {
          const lido = lerHorario(escrito);
          if (lido) this.horario.set(lido);
          else this.horarioLivre.set(true);
        }
        this.aceitesDoEnvio.set(f.aceites_do_envio);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.carregando.set(false);
        this.erroCarga.set(mensagemErro(e, 'Tente de novo em instantes.'));
      },
    });
  }

  protected resumo(documento: string): string | null {
    return RESUMO_DOS_DOCUMENTOS[documento] ?? null;
  }

  protected valor(campo: CampoDoFormulario): string {
    return this.respostas()[campo] ?? '';
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected digitar(campo: CampoDoFormulario, valor: string): void {
    this.respostas.update((r) => ({ ...r, [campo]: valor }));
  }

  protected tocar(campo: CampoDoFormulario): void {
    this.tocados.update((t) => new Set(t).add(campo));
  }

  // O campo com máscara mostra o que a pessoa digitou já formatado (o valor do input é refeito: letra no celular some na hora)
  protected digitarMascarado(campo: CampoDaTela, e: Event): void {
    const el = e.target as HTMLInputElement;
    const mascarado = campo.tipo === 'celular' ? mascararCelular(el.value) : mascararDocumento(el.value);
    el.value = mascarado;
    this.digitar(campo.nome, mascarado);
  }

  // O horário por dias e faixas: cada mudança remonta o texto que o servidor guarda (vazio enquanto alguma faixa estiver incompleta)
  private atualizarHorario(faixas: FaixaDeHorario[]): void {
    this.horario.set(faixas);
    // Só as faixas completas viram texto: a vazia ou pela metade não apaga o que já vale
    this.digitar('horario_de_atendimento', montarHorario(faixas.filter((f) => erroDaFaixa(f) === null)));
  }

  protected marcarDia(faixa: number, dia: number, marcado: boolean): void {
    this.atualizarHorario(this.horario().map((f, i) => (i === faixa ? { ...f, dias: f.dias.map((d, j) => (j === dia ? marcado : d)) } : f)));
  }

  protected mudarHora(faixa: number, qual: 'de' | 'ate', valor: string): void {
    this.atualizarHorario(this.horario().map((f, i) => (i === faixa ? { ...f, [qual]: valor } : f)));
  }

  protected adicionarFaixa(): void {
    if (this.horario().length >= MAXIMO_DE_FAIXAS) return;
    // A segunda faixa já vem com o sábado de manhã de sugestão: é o que mais falta depois de "segunda a sexta"
    this.atualizarHorario([...this.horario(), this.horario().length === 1 ? comDias([5], '09:00', '13:00') : faixaVazia()]);
  }

  protected removerFaixa(faixa: number): void {
    this.atualizarHorario(this.horario().filter((_, i) => i !== faixa));
  }

  protected escolherHorario(): void {
    this.horarioLivre.set(false);
    this.horario.set([faixaVazia()]);
    this.digitar('horario_de_atendimento', '');
  }

  // O que está errado no campo: obrigatório vazio (depois de tentar avançar) ou o formato (também ao sair do campo)
  protected mensagemDoCampo(campo: CampoDaTela): string | null {
    const escrito = this.valor(campo.nome).trim();
    const mostrar = this.tentou() || this.tocados().has(campo.nome);
    if (campo.tipo === 'horario' && !this.horarioLivre()) {
      if (!this.tentou()) return null;
      const ruim = this.horario().find((f) => f.dias.some(Boolean) && erroDaFaixa(f) !== null);
      if (ruim) return erroDaFaixa(ruim);
      return escrito ? null : (campo.vazio ?? 'Preencha este campo.');
    }
    if (!escrito) return this.tentou() && campo.obrigatorio ? (campo.vazio ?? 'Preencha este campo.') : null;
    if (!mostrar) return null;
    if (campo.tipo === 'documento') return erroDoDocumento(escrito);
    if (campo.tipo === 'celular') return erroDoCelular(escrito);
    return null;
  }

  // Liga o campo à sua dica e ao seu erro (o leitor de tela lê os dois ao entrar nele)
  protected descricao(campo: CampoDaTela): string | null {
    const ids: string[] = [];
    if (this.mensagemDoCampo(campo)) ids.push('erro-' + campo.nome);
    else if (campo.ajuda) ids.push('dica-' + campo.nome);
    return ids.length > 0 ? ids.join(' ') : null;
  }

  protected invalido(campo: CampoDaTela): boolean {
    return this.mensagemDoCampo(campo) !== null;
  }

  protected voltar(): void {
    this.erro.set(null);
    this.tentou.set(false);
    this.passo.update((p) => Math.max(0, p - 1));
    this.irParaOTitulo();
  }

  // O rascunho do passo atual vai ao servidor se houver o que guardar; se o servidor recusar, a pessoa fica na tela com o erro (nada se perde em silêncio)
  protected continuarDepois(e: Event): void {
    e.preventDefault();
    const ir = () => void this.router.navigateByUrl('/conta/aguardando');
    const rascunho = this.respostasParaEnviar();
    // O que está com formato errado (documento ou celular incompletos) fica fora: o servidor recusaria o rascunho todo
    for (const c of this.camposDoPasso()) {
      const v = rascunho[c.nome];
      if (v && ((c.tipo === 'documento' && erroDoDocumento(v)) || (c.tipo === 'celular' && erroDoCelular(v)))) delete rascunho[c.nome];
    }
    const escrito = Object.entries(rascunho).some(([campo, v]) => campo !== 'nicho' && !!v);
    if (!escrito || this.salvando()) {
      ir();
      return;
    }
    this.salvando.set(true);
    this.servico.salvarAtivacao(rascunho).subscribe({ next: ir, error: (e: unknown) => this.falhou(e) });
  }

  // Cada passo salva o rascunho (o servidor guarda o que vier); o último passo salva e envia
  protected continuar(): void {
    if (this.salvando()) return;
    this.tentou.set(true);
    if (!this.noPassoDosTermos() && this.camposDoPasso().some((c) => this.invalido(c))) {
      this.erro.set(null);
      this.focar('.dr-campo--invalido :is(input, select, textarea)');
      return;
    }
    if (this.noPassoDosTermos() && (this.aceitesDoEnvio().length === 0 || !this.aceitouTudo())) {
      this.erro.set('Aceite todos os documentos para enviar.');
      this.focar('#ativacao-aceite');
      return;
    }
    this.erro.set(null);
    this.salvando.set(true);
    this.servico.salvarAtivacao(this.respostasParaEnviar()).subscribe({
      next: () => {
        if (!this.noPassoDosTermos()) {
          this.salvando.set(false);
          this.tentou.set(false);
          this.passo.update((p) => p + 1);
          this.irParaOTitulo();
          return;
        }
        this.enviar();
      },
      error: (e: unknown) => this.falhou(e),
    });
  }

  private enviar(): void {
    const aceites = this.aceitesDoEnvio().map((t) => ({ documento: t.documento, versao: t.versao }));
    this.servico.enviarAtivacao(aceites).subscribe({
      next: () => void this.router.navigateByUrl('/conta/aguardando'),
      error: (e: unknown) => this.falhou(e),
    });
  }

  // O que vai ao servidor: só o que foi escrito (campo vazio sai do rascunho)
  private respostasParaEnviar(): RespostasDoFormulario {
    const saida: RespostasDoFormulario = {};
    for (const [campo, valor] of Object.entries(this.respostas())) {
      if (valor && valor.trim()) saida[campo as CampoDoFormulario] = valor.trim();
    }
    if (!saida.horario_de_atendimento && this.horarioSalvo && !this.horarioLivre()) saida.horario_de_atendimento = this.horarioSalvo;
    return saida;
  }

  private falhou(e: unknown): void {
    this.salvando.set(false);
    if (e instanceof HttpErrorResponse && e.status === 409) {
      // Já enviado (em outra aba) ou o cliente não está mais pendente: a tela de espera diz o que vale
      void this.router.navigateByUrl('/conta/aguardando');
      return;
    }
    this.erro.set(mensagemErro(e, 'Não foi possível salvar. Tente de novo em instantes.'));
  }

  // Ao trocar de passo: volta ao topo e leva o foco ao título do passo, para quem usa leitor de tela ou teclado saber onde está
  private irParaOTitulo(): void {
    afterNextRender(
      () => {
        const janela = this.documento.defaultView;
        if (janela && typeof janela.scrollTo === 'function') janela.scrollTo(0, 0);
        this.raiz.nativeElement.querySelector<HTMLElement>('#ativacao-passo')?.focus({ preventScroll: true });
      },
      { injector: this.injetor },
    );
  }

  private focar(seletor: string): void {
    afterNextRender(() => this.raiz.nativeElement.querySelector<HTMLElement>(seletor)?.focus(), { injector: this.injetor });
  }
}
