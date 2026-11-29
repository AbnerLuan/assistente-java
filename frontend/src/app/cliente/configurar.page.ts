import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { NumerosService } from '../numeros/numeros.service';
import { mensagemErro } from '../shared/erro';
import {
  AtendimentoDoCliente,
  ComoResponde,
  ConfigurarService,
  DIAS_DA_SEMANA,
  DiaDaSemana,
  FUSOS_DO_BRASIL,
  FaixaDeHorario,
  HorarioDoCliente,
} from './configurar.service';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { ROTULO_DO_COMO_RESPONDE } from './rotulos-do-cliente';

const ROTULO_DO_DIA: Record<DiaDaSemana, string> = {
  seg: 'Segunda',
  ter: 'Terça',
  qua: 'Quarta',
  qui: 'Quinta',
  sex: 'Sexta',
  sab: 'Sábado',
  dom: 'Domingo',
};

const MODOS_ESCOLHIDOS: ComoResponde[] = ['ia_primeiro', 'humano_primeiro', 'so_fora_do_horario', 'desligado'];
const LIMITE_INSTRUCOES = 4000;
const LIMITE_INFORMACOES = 30000;
const LIMITE_MENSAGEM = 500;

// Duas faixas por dia bastam para manhã e tarde; o que vier a mais do servidor é preservado na gravação
interface DiaEditavel {
  dia: DiaDaSemana;
  aberto: boolean;
  faixas: FaixaDeHorario[];
}

// "08:00–12:00 e 13:30–18:00" ou "fechado"
export function resumoDoDia(faixas: FaixaDeHorario[]): string {
  const validas = faixas.filter(([a, b]) => a && b);
  return validas.length ? validas.map(([a, b]) => `${a}–${b}`).join(' e ') : 'fechado';
}

// A frase da prévia do horário: o que a IA faz dentro e fora dele, pelo "como responde" escolhido
export function fraseDoHorario(como: string): string {
  if (como === 'desligado') return 'A IA está pausada: não responde em nenhum horário.';
  if (como === 'so_fora_do_horario') return 'Nestes horários a equipe atende; fora deles a IA responde.';
  if (como === 'humano_primeiro') return 'Nestes horários a equipe responde primeiro; a IA cobre a demora.';
  if (como === 'acompanhado') return 'A equipe do Deu Retorno acompanha o atendimento.';
  return 'A IA responde sempre; nestes horários a equipe também está disponível para assumir.';
}

// O 422 de IA sem provedor fala em "nuvem" e "endpoint": a dona da clínica lê "fale com a gente"
export function erroAmigavel(erro: unknown): string {
  const texto = mensagemErro(erro, 'Não foi possível salvar. Tente de novo.');
  return /n[ãa]o configurad/i.test(texto) ? 'A IA ainda não pode ser ligada neste número. Fale com a gente.' : texto;
}

// Configurar a IA (spec P, P2, D6): em passos curtos para o celular. Só os campos da D6; o resto da configuração é da equipe.
@Component({
  selector: 'app-configurar-do-cliente',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Configurar a IA</h1>

    @if (semNumero()) {
      <div class="otz-estado" data-sem-numero>
        <p class="otz-estado__titulo">Conecte o WhatsApp da clínica primeiro</p>
        <p class="otz-estado__texto">
          Primeiro conecte o WhatsApp da clínica; depois você ajusta como a IA responde.
        </p>
        @if (painel.temNoMenu('whatsapp')) {
          <a class="otz-botao cliente-alvo" routerLink="/cliente/whatsapp">Conectar WhatsApp</a>
        }
      </div>
    } @else if (erroDeCarga(); as mensagem) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="carga">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
      </div>
    } @else if (carregando()) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    } @else {
      <p class="otz-kpi__referencia" data-passo-atual>Passo {{ passo() }} de {{ total }}</p>

      @if (salvo()) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>Configuração salva.</span>
        </div>
      }
      @if (erro()) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="gravar">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
        </div>
      }

      <form class="otz-grade" novalidate (submit)="$event.preventDefault(); avancar()" data-form>
        @switch (passo()) {
          @case (1) {
            <section class="otz-card" aria-labelledby="cfg-como" data-passo="como">
              <h2 class="otz-secao__titulo" id="cfg-como">Como a IA responde</h2>
              @if (acompanhado()) {
                <p data-acompanhado>{{ rotulos['acompanhado'].texto }}</p>
              } @else {
                <div class="cliente-lista" role="radiogroup" aria-labelledby="cfg-como">
                  @for (m of modos; track m) {
                    <label class="cliente-linha" [attr.data-modo]="m">
                      <span class="cliente-linha__topo">
                        <input
                          type="radio"
                          name="como_responde"
                          [value]="m"
                          [checked]="como() === m"
                          (change)="como.set(m)"
                        />
                        <span class="cliente-linha__nome">{{ rotulos[m].titulo }}</span>
                      </span>
                      <span class="cliente-linha__previa">{{ rotulos[m].texto }}</span>
                    </label>
                  }
                </div>
              }
            </section>
          }
          @case (2) {
            <section class="otz-card" aria-labelledby="cfg-sabe" data-passo="sabe">
              <h2 class="otz-secao__titulo" id="cfg-sabe">O que a IA sabe</h2>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cfg-instrucoes">Instruções para a IA</label>
                <textarea
                  class="otz-campo__controle"
                  id="cfg-instrucoes"
                  rows="6"
                  [maxLength]="limiteInstrucoes"
                  [value]="instrucoes()"
                  (input)="instrucoes.set(valorDe($event))"
                ></textarea>
                <p class="otz-kpi__referencia">
                  Como ela deve falar e o que nunca deve fazer. {{ instrucoes().length }}/{{ limiteInstrucoes }}
                </p>
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cfg-informacoes">Informações da clínica</label>
                <textarea
                  class="otz-campo__controle"
                  id="cfg-informacoes"
                  rows="8"
                  [maxLength]="limiteInformacoes"
                  [value]="informacoes()"
                  (input)="informacoes.set(valorDe($event))"
                ></textarea>
                <p class="otz-kpi__referencia">
                  Serviços, preços e perguntas frequentes. {{ informacoes().length }}/{{ limiteInformacoes }}
                </p>
              </div>
            </section>
          }
          @case (3) {
            <section class="otz-card" aria-labelledby="cfg-horario" data-passo="horario">
              <h2 class="otz-secao__titulo" id="cfg-horario">Horário de atendimento</h2>
              <ul class="cliente-lista">
                @for (d of dias(); track d.dia; let i = $index) {
                  <li class="cliente-linha" [attr.data-dia]="d.dia">
                    <label class="cliente-linha__topo">
                      <span class="cliente-linha__nome">{{ rotuloDoDia[d.dia] }}</span>
                      <input
                        type="checkbox"
                        [checked]="d.aberto"
                        [attr.aria-label]="'Aberto na ' + rotuloDoDia[d.dia]"
                        (change)="alternarDia(i, $any($event.target).checked)"
                      />
                    </label>
                    @if (d.aberto) {
                      @for (f of d.faixas; track $index; let j = $index) {
                        <div class="cliente-acoes">
                          <input
                            class="otz-campo__controle"
                            type="time"
                            [value]="f[0]"
                            [attr.aria-label]="'Abre, faixa ' + (j + 1) + ', ' + rotuloDoDia[d.dia]"
                            (input)="mudarHora(i, j, 0, valorDe($event))"
                          />
                          <span aria-hidden="true">às</span>
                          <input
                            class="otz-campo__controle"
                            type="time"
                            [value]="f[1]"
                            [attr.aria-label]="'Fecha, faixa ' + (j + 1) + ', ' + rotuloDoDia[d.dia]"
                            (input)="mudarHora(i, j, 1, valorDe($event))"
                          />
                        </div>
                      }
                      @if (d.faixas.length < 2) {
                        <button type="button" class="cliente-link" (click)="acrescentarFaixa(i)">
                          Acrescentar outra faixa (depois do almoço, por exemplo)
                        </button>
                      }
                    }
                  </li>
                }
              </ul>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cfg-fuso">Fuso horário</label>
                <select class="otz-campo__controle" id="cfg-fuso" (change)="fuso.set(valorDe($event))">
                  @for (f of fusos(); track f.valor) {
                    <option [value]="f.valor" [selected]="fuso() === f.valor">{{ f.rotulo }}</option>
                  }
                </select>
              </div>
              <div class="otz-card" data-previa aria-live="polite">
                <h3 class="otz-secao__titulo">Como vai ficar</h3>
                <ul class="cliente-lista">
                  @for (d of dias(); track d.dia) {
                    <li data-previa-dia [attr.data-dia]="d.dia">
                      <strong>{{ rotuloDoDia[d.dia] }}:</strong> {{ d.aberto ? resumo(d.faixas) : 'fechado' }}
                    </li>
                  }
                </ul>
                <p class="otz-kpi__referencia" data-previa-frase>{{ frase() }}</p>
              </div>
            </section>
          }
          @default {
            <section class="otz-card" aria-labelledby="cfg-mensagens" data-passo="mensagens">
              <h2 class="otz-secao__titulo" id="cfg-mensagens">Mensagens e avisos</h2>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cfg-passar">Mensagem ao passar para a equipe (obrigatória)</label>
                <textarea
                  class="otz-campo__controle"
                  id="cfg-passar"
                  rows="3"
                  required
                  [attr.aria-invalid]="mensagemVazia() ? true : null"
                  [maxLength]="limiteMensagem"
                  [value]="mensagemAoPassar()"
                  (input)="mensagemAoPassar.set(valorDe($event))"
                ></textarea>
                @if (mensagemVazia()) {
                  <p class="otz-campo__erro" data-erro-mensagem>
                    <i class="pi pi-exclamation-circle" aria-hidden="true"></i>Escreva a mensagem que o cliente recebe.
                  </p>
                }
                <p class="otz-kpi__referencia">
                  O que o cliente lê quando a IA chama a equipe. {{ mensagemAoPassar().length }}/{{ limiteMensagem }}
                </p>
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="cfg-aviso">Avisar quando um cliente esperar (minutos)</label>
                <input
                  class="otz-campo__controle"
                  id="cfg-aviso"
                  type="number"
                  inputmode="numeric"
                  min="1"
                  max="240"
                  [value]="avisarMin()"
                  (input)="avisarMin.set(numeroDe($event))"
                />
              </div>
            </section>
          }
        }

        <div class="cliente-acoes">
          @if (passo() > 1) {
            <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-voltar (click)="voltar()">
              Voltar
            </button>
          }
          @if (passo() < total) {
            <button type="submit" class="otz-botao cliente-alvo" data-continuar>Continuar</button>
          } @else {
            <button type="submit" class="otz-botao cliente-alvo" data-salvar [disabled]="salvando()">
              {{ salvando() ? 'Salvando…' : 'Salvar' }}
            </button>
          }
        </div>
      </form>
    }
  `,
})
export class ConfigurarPage {
  private readonly servico = inject(ConfigurarService);
  private readonly numeros = inject(NumerosService);
  protected readonly painel = inject(PainelDoClienteService);

  protected readonly total = 4;
  protected readonly modos = MODOS_ESCOLHIDOS;
  protected readonly rotulos = ROTULO_DO_COMO_RESPONDE;
  protected readonly rotuloDoDia = ROTULO_DO_DIA;
  protected readonly limiteInstrucoes = LIMITE_INSTRUCOES;
  protected readonly limiteInformacoes = LIMITE_INFORMACOES;
  protected readonly limiteMensagem = LIMITE_MENSAGEM;

  protected readonly passo = signal(1);
  protected readonly carregando = signal(true);
  protected readonly salvando = signal(false);
  protected readonly salvo = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly erroDeCarga = signal<string | null>(null);

  protected readonly como = signal<ComoResponde>('ia_primeiro');
  protected readonly acompanhado = signal(false);
  protected readonly instrucoes = signal('');
  protected readonly informacoes = signal('');
  protected readonly dias = signal<DiaEditavel[]>([]);
  protected readonly fuso = signal('America/Sao_Paulo');
  protected readonly mensagemAoPassar = signal('');
  protected readonly avisarMin = signal(10);

  // O cliente tem um número; se tiver mais, a configuração é do primeiro (o do plano atual é um só)
  private readonly numeroId = computed(() => this.numeros.lista()[0]?.id ?? null);
  protected readonly semNumero = computed(() => !this.numeros.carregando() && this.numeros.lista().length === 0 && !this.numeros.erro());
  // O fuso atual do número entra na lista mesmo fora dela, para a tela não trocar o que está gravado sem a pessoa pedir
  protected readonly fusos = computed(() =>
    FUSOS_DO_BRASIL.some((f) => f.valor === this.fuso())
      ? FUSOS_DO_BRASIL
      : [{ valor: this.fuso(), rotulo: this.fuso() }, ...FUSOS_DO_BRASIL],
  );
  protected readonly frase = computed(() => fraseDoHorario(this.acompanhado() ? 'acompanhado' : this.como()));
  protected readonly resumo = resumoDoDia;
  protected readonly mensagemVazia = computed(() => this.passo() === this.total && this.tentouSalvar() && !this.mensagemAoPassar().trim());
  private readonly tentouSalvar = signal(false);

  private carregadoDe: number | null = null;

  constructor() {
    // O Início leva ao horário (?passo=3); passo fora de 1 a 4 é ignorado
    const pedido = Number(inject(ActivatedRoute).snapshot.queryParamMap.get('passo'));
    if (Number.isInteger(pedido) && pedido >= 1 && pedido <= this.total) this.passo.set(pedido);
    this.numeros.carregar();
    effect(() => {
      const id = this.numeroId();
      if (id === null || id === this.carregadoDe) return;
      this.carregadoDe = id;
      untracked(() => this.carregar(id));
    });
    effect(() => {
      if (this.numeros.erro()) {
        untracked(() => {
          this.erroDeCarga.set(this.numeros.erro());
          this.carregando.set(false);
        });
      }
    });
  }

  private carregar(id: number): void {
    this.carregando.set(true);
    this.servico.obter(id).subscribe({
      next: (c) => {
        this.aplicar(c);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.erroDeCarga.set(mensagemErro(e, 'Não foi possível carregar a configuração. Tente de novo.'));
        this.carregando.set(false);
      },
    });
  }

  private aplicar(c: AtendimentoDoCliente): void {
    this.acompanhado.set(c.como_responde === 'acompanhado');
    if (c.como_responde !== 'acompanhado') this.como.set(c.como_responde);
    this.instrucoes.set(c.instrucoes ?? '');
    this.informacoes.set(c.informacoes ?? '');
    this.fuso.set(c.fuso || 'America/Sao_Paulo');
    this.mensagemAoPassar.set(c.mensagem_ao_passar ?? '');
    this.avisarMin.set(c.avisar_sem_resposta_min ?? 10);
    this.dias.set(
      DIAS_DA_SEMANA.map((dia) => {
        const faixas = (c.horario?.[dia] ?? []).map((f) => [f[0], f[1]] as FaixaDeHorario);
        return { dia, aberto: faixas.length > 0, faixas };
      }),
    );
    this.horarioOriginal = c.horario;
  }

  private horarioOriginal: HorarioDoCliente | null = null;

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected numeroDe(evento: Event): number {
    return Number((evento.target as HTMLInputElement).value);
  }

  protected alternarDia(indice: number, aberto: boolean): void {
    this.dias.update((lista) =>
      lista.map((d, i) =>
        i === indice ? { ...d, aberto, faixas: aberto && d.faixas.length === 0 ? [['08:00', '18:00']] : d.faixas } : d,
      ),
    );
  }

  protected acrescentarFaixa(indice: number): void {
    this.dias.update((lista) =>
      lista.map((d, i) => (i === indice ? { ...d, faixas: [...d.faixas, ['13:30', '18:00'] as FaixaDeHorario] } : d)),
    );
  }

  protected mudarHora(indice: number, faixa: number, ponta: 0 | 1, valor: string): void {
    this.dias.update((lista) =>
      lista.map((d, i) => {
        if (i !== indice) return d;
        const faixas = d.faixas.map((f, j) => (j === faixa ? (ponta === 0 ? [valor, f[1]] : [f[0], valor]) : f) as FaixaDeHorario);
        return { ...d, faixas };
      }),
    );
  }

  protected voltar(): void {
    this.passo.update((p) => Math.max(1, p - 1));
  }

  protected avancar(): void {
    this.salvo.set(false);
    if (this.passo() < this.total) {
      this.passo.update((p) => p + 1);
      return;
    }
    this.salvar();
  }

  // O horário volta ao formato do servidor: só os dias abertos com faixa, e os feriados como estavam
  private horarioParaGravar(): HorarioDoCliente {
    const horario: HorarioDoCliente = {};
    for (const d of this.dias()) {
      horario[d.dia] = d.aberto ? d.faixas.filter(([a, b]) => a && b) : [];
    }
    const feriados = this.horarioOriginal?.feriados;
    if (feriados) horario.feriados = feriados;
    return horario;
  }

  private salvar(): void {
    this.tentouSalvar.set(true);
    // A mensagem ao passar para a equipe é obrigatória: confere antes do PUT
    if (!this.mensagemAoPassar().trim()) return;
    const id = this.numeroId();
    if (id === null || this.salvando()) return;
    this.salvando.set(true);
    this.erro.set(null);
    const corpo = {
      ...(this.acompanhado() ? {} : { como_responde: this.como() }),
      instrucoes: this.instrucoes(),
      informacoes: this.informacoes(),
      horario: this.horarioParaGravar(),
      fuso: this.fuso(),
      mensagem_ao_passar: this.mensagemAoPassar().trim(),
      avisar_sem_resposta_min: this.avisarMin(),
    };
    this.servico.gravar(id, corpo).subscribe({
      next: (c) => {
        this.salvando.set(false);
        this.salvo.set(true);
        this.aplicar(c);
        // Salvar pela primeira vez marca o passo "revisar as instruções": o painel se relê para o Início refletir
        this.painel.carregar(true).subscribe();
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.erro.set(erroAmigavel(e));
      },
    });
  }
}
