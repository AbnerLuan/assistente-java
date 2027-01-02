import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { Numero, PreviaEnvio } from '../../core/api';
import { NumerosService } from '../../numeros/numeros.service';
import { BASE_DOS_ENVIOS, CONTEXTO_DOS_ENVIOS } from './contexto-dos-envios';
import { Avisos } from '../../shared/avisos';
import { PerguntaConfirmacao, Confirmacao } from '../../shared/confirmacao';
import { mensagemErro } from '../../shared/erro';
import { apararComoServidor, caracteres } from '../../shared/aparar';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { AjudaImports } from '../../shared/ajuda';
import {
  ERRO_ENVIO,
  EnviosService,
  LIMITES_ENVIO,
  ROTULO_MOTIVO_INVALIDO,
  duracaoLegivel,
  telefoneEnvio,
} from './envios.service';
import { ErroLeituraCsv, lerArquivoCsv, valoresDoTexto } from './leitura-csv';

function minutos(hora: string): number {
  const casou = /^([01]\d|2[0-3]):([0-5]\d)$/.exec(hora);
  return casou ? Number(casou[1]) * 60 + Number(casou[2]) : NaN;
}

export function intervaloValido(minimo: number, maximo: number): boolean {
  return (
    Number.isInteger(minimo) &&
    Number.isInteger(maximo) &&
    minimo >= LIMITES_ENVIO.intervaloMin &&
    maximo <= LIMITES_ENVIO.intervaloMax &&
    maximo >= minimo + LIMITES_ENVIO.folga
  );
}

export function janelaValida(inicio: string, fim: string): boolean {
  const a = minutos(inicio);
  const b = minutos(fim);
  return (
    !Number.isNaN(a) &&
    !Number.isNaN(b) &&
    a >= minutos(LIMITES_ENVIO.janelaAbreAPartirDe) &&
    b <= minutos(LIMITES_ENVIO.janelaFechaAte) &&
    b - a >= LIMITES_ENVIO.janelaMinMinutos
  );
}

// O texto do `detail` do servidor (código fixo) traduzido; outro erro vai pelo mensagemErro.
export function textoDoErroEnvio(e: unknown, padrao: string): string {
  if (e instanceof HttpErrorResponse && e.error && typeof e.error === 'object') {
    const detalhe = (e.error as { detail?: unknown }).detail;
    if (typeof detalhe === 'string' && Object.hasOwn(ERRO_ENVIO, detalhe)) return ERRO_ENVIO[detalhe];
  }
  return mensagemErro(e, padrao);
}

// Spec 26: criar um envio em massa. A lista é conferida no servidor (prévia) antes de iniciar, e a
// prévia vale só para a lista, o número e o intervalo com que foi feita.
// TODO(design-system): caixa de seleção (checkbox) e barra de progresso (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-envio-novo-page',
  imports: [RouterLink, AjudaImports],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './envios.page.css',
  template: `
    @if (listaNoCelular) {
      <a class="cliente-voltar" [routerLink]="base"><i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar aos envios</a>
    }
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Novo envio em massa</h1>
        <p class="otz-cabecalho-pagina__subtitulo">Escreva a mensagem, carregue os telefones e confira a lista.</p>
      </div>
      @if (!listaNoCelular) {
        <div class="otz-cabecalho-pagina__acoes">
          <a class="otz-botao otz-botao--secundario" [routerLink]="base">
            <i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar aos envios
          </a>
        </div>
      }
    </header>

    <div class="otz-mensagem otz-mensagem--alerta" role="note" data-aviso-risco>
      <p class="envios__nota">
        Mensagens em massa podem fazer o WhatsApp banir o número. Envie só para quem autorizou receber mensagens deste
        número (LGPD) e ofereça como sair da lista.
      </p>
    </div>

    <form class="envios__form" (submit)="$event.preventDefault(); iniciar()">
      <section class="otz-card" aria-labelledby="novo-titulo-mensagem">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="novo-titulo-mensagem">Mensagem e origem</h2>
        </div>
        <div class="envios__secao">
          <div class="otz-campo envios__campo-curto">
            <label class="otz-campo__rotulo" for="novo-numero">Número de origem</label>
            <select
              class="otz-campo__controle"
              id="novo-numero"
              [disabled]="!conectados().length"
              (change)="numeroId.set(+$any($event.target).value || null)"
            >
              <option value="" [selected]="numeroId() === null">Escolha o número</option>
              @for (n of conectados(); track n.id) {
                <option [value]="n.id" [selected]="numeroId() === n.id">{{ n.apelido }}</option>
              }
            </select>
            @if (!conectados().length && !carregandoNumeros()) {
              <p class="otz-campo__erro" role="status" data-sem-numero>Nenhum número conectado.</p>
            }
          </div>

          <div class="otz-campo envios__campo-curto">
            <label class="otz-campo__rotulo" for="novo-nome">Nome do envio (opcional)</label>
            <input
              class="otz-campo__controle"
              id="novo-nome"
              type="text"
              [attr.maxlength]="limites.nome"
              [value]="nome()"
              (input)="nome.set($any($event.target).value)"
            />
          </div>

          <div class="otz-campo" [class.otz-campo--invalido]="textoInvalido()">
            <div class="envios__rotulo">
              <label class="otz-campo__rotulo" for="novo-texto">Mensagem</label>
              <span class="envios__contador" data-contador>{{ tamanhoTexto() }}/{{ limites.texto }}</span>
            </div>
            <textarea
              class="otz-campo__controle envios__texto"
              id="novo-texto"
              rows="5"
              [attr.aria-invalid]="textoInvalido()"
              [attr.aria-describedby]="textoInvalido() ? 'novo-texto-erro' : null"
              [value]="texto()"
              (input)="texto.set($any($event.target).value)"
            ></textarea>
            @if (textoInvalido()) {
              <p id="novo-texto-erro" class="otz-campo__erro">
                {{ tamanhoTexto() ? 'A mensagem passa de ' + limites.texto + ' caracteres.' : 'Escreva a mensagem.' }}
              </p>
            }
          </div>
        </div>
      </section>

      <section class="otz-card" aria-labelledby="novo-titulo-lista">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="novo-titulo-lista">Destinatários</h2>
          <div class="otz-secao__contadores">
            <span class="otz-tag otz-tag--neutra" data-contagem-valores>{{ valores().length === 1 ? '1 telefone colado' : valores().length + ' telefones colados' }}</span>
          </div>
        </div>
        <div class="envios__secao">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="novo-colado">Telefones, um por linha ou separados por vírgula</label>
            <textarea
              class="otz-campo__controle envios__texto"
              id="novo-colado"
              rows="6"
              [value]="colado()"
              (input)="colado.set($any($event.target).value)"
            ></textarea>
          </div>
          <div class="envios__linha">
            <label class="otz-botao otz-botao--secundario envios__arquivo" for="novo-arquivo">
              <i class="pi pi-upload" aria-hidden="true"></i>Carregar arquivo CSV
            </label>
            <input
              class="otz-sr-only"
              id="novo-arquivo"
              type="file"
              accept=".csv,.txt,text/csv,text/plain"
              (change)="arquivoEscolhido($event)"
            />
            <button class="otz-botao" type="button" data-conferir [disabled]="!podeConferir()" (click)="conferir()">
              <i class="pi pi-search" aria-hidden="true"></i>{{ conferindo() ? 'Conferindo…' : 'Conferir lista' }}
            </button>
          </div>
          <p class="envios__nota">
            No CSV, a coluna é a de cabeçalho telefone, celular, whatsapp ou phone; sem cabeçalho, a primeira. Até 1 MB.
            Até {{ limites.valoresRecebidos }} valores por conferência e {{ limites.destinatarios }} telefones válidos
            por envio.
          </p>
          @if (erroArquivo()) {
            <p class="otz-campo__erro" role="alert" data-erro-arquivo>{{ erroArquivo() }}</p>
          }
          @if (erroPrevia()) {
            <p class="otz-campo__erro" role="alert" data-erro-previa>{{ erroPrevia() }}</p>
          }

          @if (previaValida(); as p) {
            <div class="envios__previa" data-previa>
              <div class="otz-secao__contadores">
                <span class="otz-tag otz-tag--concluido" data-n-validos>
                  <i class="pi pi-check" aria-hidden="true"></i>{{ p.validos.length }} válidos
                </span>
                <span class="otz-tag otz-tag--erro" data-n-invalidos>
                  <i class="pi pi-times-circle" aria-hidden="true"></i>{{ invalidos().length }} inválidos
                </span>
                <span class="otz-tag otz-tag--neutra" data-n-repetidos>{{ p.duplicados.length }} repetidos</span>
                <span class="otz-tag otz-tag--neutra" data-n-bot>{{ p.do_bot.length }} do próprio bot</span>
              </div>
              @if (p.validos.length > limites.destinatarios) {
                <p class="otz-campo__erro" role="alert" data-muitos>
                  A lista tem {{ p.validos.length }} telefones válidos; o máximo por envio é {{ limites.destinatarios }}.
                </p>
              }
              @if (invalidos().length) {
                <div class="otz-tabela-rolagem">
                  <table role="table" [attr.data-lista-no-celular]="listaNoCelular ? '' : null" class="otz-tabela otz-tabela--compacta" aria-label="Valores inválidos">
                    <thead role="rowgroup">
                      <tr role="row">
                        <th role="columnheader" scope="col">Valor</th>
                        <th role="columnheader" scope="col">Motivo</th>
                      </tr>
                    </thead>
                    <tbody role="rowgroup">
                      @for (i of invalidos(); track $index) {
                        <tr role="row" data-invalido>
                          <td role="cell" class="envios__token"><code>{{ i.valor }}</code></td>
                          <td role="cell" data-rotulo="Motivo">{{ motivoInvalido(i.motivo) }}</td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              }
              @if (p.do_bot.length) {
                <p class="envios__nota" data-bot>Ficam fora por serem de números do próprio bot: {{ telefones(p.do_bot) }}.</p>
              }
              @if (p.duplicados.length) {
                <p class="envios__nota" data-repetidos>Entram uma vez só: {{ telefones(p.duplicados) }}.</p>
              }
            </div>
          }
        </div>
      </section>

      <section class="otz-card" aria-labelledby="novo-titulo-ritmo">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="novo-titulo-ritmo">Ritmo e horário</h2>
        </div>
        <div class="envios__grade">
          <div class="otz-campo" [class.otz-campo--invalido]="intervaloInvalido()">
            <label class="otz-campo__rotulo" for="novo-min">Intervalo mínimo (s)</label>
            <input
              class="otz-campo__controle"
              id="novo-min"
              aria-describedby="novo-ritmo-apoio"
              type="number"
              inputmode="numeric"
              [attr.min]="limites.intervaloMin"
              [value]="intervaloMin()"
              (input)="intervaloMin.set(+$any($event.target).value)"
            />
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="intervaloInvalido()">
            <label class="otz-campo__rotulo" for="novo-max">Intervalo máximo (s)</label>
            <input
              class="otz-campo__controle"
              id="novo-max"
              aria-describedby="novo-ritmo-apoio"
              type="number"
              inputmode="numeric"
              [attr.max]="limites.intervaloMax"
              [value]="intervaloMax()"
              (input)="intervaloMax.set(+$any($event.target).value)"
            />
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="janelaInvalida()">
            <label class="otz-campo__rotulo" for="novo-inicio">Enviar só entre</label>
            <input
              class="otz-campo__controle"
              id="novo-inicio"
              aria-describedby="novo-ritmo-apoio"
              type="time"
              [value]="inicio()"
              (input)="inicio.set($any($event.target).value)"
            />
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="janelaInvalida()">
            <label class="otz-campo__rotulo" for="novo-fim">e<span class="otz-sr-only"> (horário final do envio)</span></label>
            <input
              class="otz-campo__controle"
              id="novo-fim"
              aria-describedby="novo-ritmo-apoio"
              type="time"
              [value]="fim()"
              (input)="fim.set($any($event.target).value)"
            />
          </div>
        </div>
        <app-apoio id="novo-ritmo-apoio" chave="envios.ritmo.apoio" />
        @if (intervaloInvalido()) {
          <p class="otz-campo__erro" role="alert" data-erro-intervalo>
            O mínimo vai de {{ limites.intervaloMin }} s e o máximo até {{ limites.intervaloMax }} s, com pelo menos
            {{ limites.folga }} s de diferença.
          </p>
        }
        @if (janelaInvalida()) {
          <p class="otz-campo__erro" role="alert" data-erro-janela>
            A janela vai de {{ limites.janelaAbreAPartirDe }} a {{ limites.janelaFechaAte }}, com pelo menos 1 hora, sem
            passar da meia-noite.
          </p>
        }
      </section>

      <section class="otz-card" aria-labelledby="novo-titulo-iniciar">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="novo-titulo-iniciar">Iniciar</h2>
        </div>
        <div class="envios__secao">
          <label class="envios__aceite" for="novo-aceite">
            <input id="novo-aceite" type="checkbox" [checked]="aceite()" (change)="aceite.set($any($event.target).checked)" />
            <span>Os destinatários autorizaram receber mensagens deste número</span>
          </label>
          @if (erroCriar()) {
            <p class="otz-campo__erro" role="alert" data-erro-criar>{{ erroCriar() }}</p>
          }
          <div class="envios__linha">
            <button class="otz-botao" type="submit" data-iniciar [disabled]="!podeIniciar()">
              <i class="pi pi-send" aria-hidden="true"></i>{{ criando() ? 'Iniciando…' : 'Iniciar envio' }}
            </button>
            @if (!podeIniciar() && !criando()) {
              <span class="envios__nota" data-motivo-bloqueio>{{ faltando() }}</span>
            }
          </div>
        </div>
      </section>
    </form>

    <section class="otz-card">
      <app-como-funciona chave="envios.comoFunciona" />
    </section>
  `,
})
export class EnvioNovoPage implements OnInit, ComAlteracoesPendentes {
  protected readonly numeros = inject(NumerosService);
  // Spec O, O5: o painel do cliente e a ficha têm a base própria; na ficha, os números são os do cliente (pelo acesso da equipe)
  private readonly contexto = inject(CONTEXTO_DOS_ENVIOS, { optional: true });
  protected readonly listaNoCelular = this.contexto?.listaNoCelular ?? false;
  protected readonly base = this.contexto?.base ?? BASE_DOS_ENVIOS;
  private readonly servico = inject(EnviosService);
  private readonly router = inject(Router);
  private readonly confirmacao = inject(Confirmacao);
  private readonly avisos = inject(Avisos);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly limites = LIMITES_ENVIO;
  protected readonly numeroId = signal<number | null>(null);
  protected readonly nome = signal('');
  protected readonly texto = signal('');
  protected readonly colado = signal('');
  protected readonly intervaloMin = signal(LIMITES_ENVIO.intervaloMinPadrao);
  protected readonly intervaloMax = signal(LIMITES_ENVIO.intervaloMaxPadrao);
  protected readonly inicio = signal(LIMITES_ENVIO.janelaInicioPadrao);
  protected readonly fim = signal(LIMITES_ENVIO.janelaFimPadrao);
  protected readonly aceite = signal(false);
  protected readonly erroArquivo = signal<string | null>(null);
  protected readonly erroPrevia = signal<string | null>(null);
  protected readonly erroCriar = signal<string | null>(null);
  protected readonly conferindo = signal(false);
  protected readonly criando = signal(false);
  // Valores lidos do CSV e acrescentados ao que foi colado
  private readonly doArquivo = signal<string[]>([]);
  private readonly feita = signal<{ chave: string; previa: PreviaEnvio } | null>(null);
  private concluido = false;
  private chave = crypto.randomUUID();
  private chaveDoConteudo = '';

  protected readonly conectados = computed<Numero[]>(() =>
    (this.contexto?.numeros ? this.contexto.numeros() : this.numeros.lista()).filter(
      (n) => n.ativo && n.status === 'conectado',
    ),
  );
  protected readonly carregandoNumeros = () =>
    this.contexto?.carregandoNumeros ? this.contexto.carregandoNumeros() : this.numeros.carregando();
  private readonly todosOsValores = computed(() => [...valoresDoTexto(this.colado()), ...this.doArquivo()]);
  // Valores maiores que o limite do servidor nem são enviados: já são inválidos
  private readonly longos = computed(() =>
    this.todosOsValores().filter((v) => v.length > LIMITES_ENVIO.tamanhoDoValor),
  );
  protected readonly valores = computed(() =>
    this.todosOsValores().filter((v) => v.length <= LIMITES_ENVIO.tamanhoDoValor),
  );
  // Spec 39, D9: pontos de código, como o servidor
  protected readonly tamanhoTexto = computed(() => caracteres(apararComoServidor(this.texto())));
  protected readonly textoInvalido = computed(() => {
    const t = this.tamanhoTexto();
    return (this.texto() !== '' && t === 0) || t > LIMITES_ENVIO.texto;
  });
  protected readonly intervaloInvalido = computed(() => !intervaloValido(this.intervaloMin(), this.intervaloMax()));
  protected readonly janelaInvalida = computed(() => !janelaValida(this.inicio(), this.fim()));

  // O que a prévia conferiu: se algo disso mudar, a prévia deixa de valer
  private readonly entradaDaPrevia = computed(() =>
    JSON.stringify([this.numeroId(), this.valores(), this.intervaloMin(), this.intervaloMax()]),
  );
  protected readonly previaValida = computed(() => {
    const f = this.feita();
    return f && f.chave === this.entradaDaPrevia() ? f.previa : null;
  });
  protected readonly invalidos = computed(() => {
    const p = this.previaValida();
    const longos = this.longos().map((v) => ({ valor: v.slice(0, LIMITES_ENVIO.tamanhoDoValor), motivo: 'tamanho_invalido' }));
    return p ? [...p.invalidos, ...longos] : longos;
  });
  protected readonly podeConferir = computed(
    () =>
      this.numeroId() !== null &&
      this.valores().length > 0 &&
      this.valores().length <= LIMITES_ENVIO.valoresRecebidos &&
      !this.intervaloInvalido() &&
      !this.conferindo(),
  );
  protected readonly faltando = computed(() => {
    if (this.numeroId() === null) return 'Escolha o número de origem.';
    if (this.tamanhoTexto() === 0 || this.textoInvalido()) return 'Escreva a mensagem.';
    if (this.intervaloInvalido()) return 'Revise o intervalo.';
    if (this.janelaInvalida()) return 'Revise a janela de horário.';
    const p = this.previaValida();
    if (!p) return 'Confira a lista antes de iniciar.';
    if (p.validos.length === 0) return 'Nenhum telefone válido na lista.';
    if (p.validos.length > LIMITES_ENVIO.destinatarios) return 'Há telefones demais na lista.';
    if (!this.aceite()) return 'Marque que os destinatários autorizaram.';
    return '';
  });
  protected readonly podeIniciar = computed(() => this.faltando() === '' && !this.criando());

  ngOnInit(): void {
    if (this.contexto?.carregarNumeros) this.contexto.carregarNumeros();
    else this.numeros.carregar();
  }

  alteracoesPendentes(): boolean {
    return (
      !this.concluido && (this.texto().trim() !== '' || this.todosOsValores().length > 0 || this.nome().trim() !== '')
    );
  }

  perguntarDescarte(pergunta: PerguntaConfirmacao): Observable<boolean> {
    return this.confirmacao.perguntar(pergunta);
  }

  protected motivoInvalido(motivo: string): string {
    return Object.hasOwn(ROTULO_MOTIVO_INVALIDO, motivo) ? ROTULO_MOTIVO_INVALIDO[motivo] : motivo;
  }

  protected telefones(lista: string[]): string {
    return lista.map(telefoneEnvio).join(', ');
  }

  protected async arquivoEscolhido(evento: Event): Promise<void> {
    const campo = evento.target as HTMLInputElement;
    const arquivo = campo.files?.[0];
    this.erroArquivo.set(null);
    if (!arquivo) return;
    try {
      this.doArquivo.set(await lerArquivoCsv(arquivo));
    } catch (e) {
      this.doArquivo.set([]);
      this.erroArquivo.set(e instanceof ErroLeituraCsv ? e.message : 'Não foi possível ler o arquivo.');
    }
    // Permite escolher o mesmo arquivo de novo
    campo.value = '';
  }

  protected conferir(): void {
    const numeroId = this.numeroId();
    if (numeroId === null || !this.podeConferir()) return;
    const entrada = this.entradaDaPrevia();
    this.conferindo.set(true);
    this.erroPrevia.set(null);
    this.servico
      .previa(numeroId, this.valores(), this.intervaloMin(), this.intervaloMax())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (previa) => {
          this.conferindo.set(false);
          this.feita.set({ chave: entrada, previa });
        },
        error: (e: unknown) => {
          this.conferindo.set(false);
          this.feita.set(null);
          this.erroPrevia.set(textoDoErroEnvio(e, 'Não foi possível conferir a lista.'));
        },
      });
  }

  protected iniciar(): void {
    const previa = this.previaValida();
    const numeroId = this.numeroId();
    if (!this.podeIniciar() || !previa || numeroId === null) return;
    const apelido = this.conectados().find((n) => n.id === numeroId)?.apelido ?? '';
    const mensagem =
      `${previa.validos.length} mensagens pelo número ${apelido}, uma a cada ${this.intervaloMin()} a ` +
      `${this.intervaloMax()} s, entre ${this.inicio()} e ${this.fim()}; cerca de ${duracaoLegivel(previa.duracao_estimada_s)}.`;
    this.confirmacao
      .perguntar({ titulo: 'Iniciar envio em massa', mensagem, confirmar: 'Iniciar envio' })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (sim) this.criar(numeroId);
      });
  }

  private criar(numeroId: number): void {
    if (this.criando()) return;
    // A mesma chave enquanto o conteúdo é o mesmo (duplo clique não cria dois envios); outro conteúdo, chave nova
    const conteudo = JSON.stringify([numeroId, this.texto(), this.valores(), this.intervaloMin(), this.intervaloMax(),
      this.inicio(), this.fim(), this.nome()]);
    if (conteudo !== this.chaveDoConteudo) {
      this.chave = crypto.randomUUID();
      this.chaveDoConteudo = conteudo;
    }
    this.criando.set(true);
    this.erroCriar.set(null);
    this.servico
      .criar({
        chave: this.chave,
        numero_id: numeroId,
        nome: this.nome().trim() || null,
        texto: apararComoServidor(this.texto()),
        numeros: this.valores(),
        intervalo_min_s: this.intervaloMin(),
        intervalo_max_s: this.intervaloMax(),
        janela_inicio: this.inicio(),
        janela_fim: this.fim(),
        aceite: true,
      })
      .subscribe({
        next: (lote) => {
          this.concluido = true;
          if (this.destroyRef.destroyed) return;
          this.avisos.sucesso('Envio iniciado.');
          void this.router.navigate([this.base, lote.id]);
        },
        error: (e: unknown) => {
          this.criando.set(false);
          if (e instanceof HttpErrorResponse && e.status === 409) this.chave = crypto.randomUUID();
          this.erroCriar.set(textoDoErroEnvio(e, 'Não foi possível iniciar o envio.'));
        },
      });
  }
}
