import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { catchError, debounceTime, distinctUntilChanged, firstValueFrom, of, switchMap } from 'rxjs';
import { ConversaAtendimento } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { NaoEncontradaPage } from '../../layout/nao-encontrada.page';
import { Confirmacao } from '../../shared/confirmacao';
import { mensagemErro } from '../../shared/erro';
import { contatoDoWhatsapp } from '../../shared/formatos-da-equipe';
import { erroDoNumero, mascararTelefone } from '../mascara-do-telefone';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { AgendaService } from './agenda.service';
import {
  CalendarioDaAgenda,
  DIAS_DA_SEMANA,
  EntradaDaEspera,
  EntradaIn,
  ListaDeEsperaOut,
  PERIODOS_DO_DIA,
  horaDaOferta,
} from './agenda.tipos';
import { telefoneParaGravar } from './dialogo-marcar';
import { textoDoErro } from './erros-do-calendario';
import { errosDoServidor } from './validacoes-da-agenda';

// Agenda › Lista de espera (spec AG6, DG6.8): quem espera um horário, por serviço, com o que pediu e, se já recebeu a oferta, "ofertado ... vale até ...". A equipe inclui
// (nome e telefone: acha ou abre a conversa) e tira da lista. O número no topo são os horários que a lista de espera recuperou nos últimos 30 dias.
@Component({
  selector: 'app-espera-da-agenda',
  imports: [RouterLink, NaoEncontradaPage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css', './cal-dialogo.css'],
  template: `
    @if (naoEncontrada()) {
      <app-nao-encontrada-page />
    } @else {
      <div class="agenda-topo">
        <h1 class="otz-cabecalho-pagina__titulo">Lista de espera</h1>
        <div class="cliente-acoes">
          <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda" data-voltar>Voltar à agenda</a>
        </div>
      </div>

      @if (erro(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="espera">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
        </div>
      }
      @if (aviso(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-aviso="espera">
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
        </div>
      }

      @if (lista(); as l) {
        @if (!l.ligada) {
          <p class="otz-kpi__referencia" data-desligada>
            A lista de espera não está ligada nesta agenda. Ligue em <a routerLink="/cliente/agenda/configurar" data-ligar>Configurar › IA e avisos</a>.
          </p>
        } @else {
          <section class="otz-card otz-kpi" aria-labelledby="esp-indicador" data-cartao="recuperados">
            <h2 class="otz-secao__titulo" id="esp-indicador">Horários recuperados</h2>
            <p class="otz-kpi__valor" data-recuperados>{{ l.recuperados }}</p>
            <p class="otz-kpi__referencia">Horários que abriram e a lista de espera reocupou nos últimos {{ l.dias_do_indicador }} dias.</p>
          </section>
        }

        @if (podeEditar() && l.ligada) {
          <section class="otz-card" aria-labelledby="esp-incluir">
            <h2 class="otz-secao__titulo" id="esp-incluir">Incluir na lista</h2>
            <form class="agenda-linha" novalidate (submit)="$event.preventDefault(); incluir()" data-incluir>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="esp-servico">Serviço</label>
                <select
                  class="otz-campo__controle"
                  id="esp-servico"
                  [value]="servicoId()"
                  [attr.aria-invalid]="erroDe('servico_id') ? 'true' : null"
                  [attr.aria-describedby]="erroDe('servico_id') ? 'esp-servico-erro' : null"
                  (change)="escolherServico($event)"
                >
                  <option value="0">Escolha…</option>
                  @for (s of servicos(); track s.id) {
                    <option [value]="s.id">{{ s.nome }}</option>
                  }
                </select>
                @if (erroDe('servico_id'); as e) {
                  <p class="otz-campo__erro" role="alert" id="esp-servico-erro" data-erro-campo data-erro="servico_id">{{ e }}</p>
                }
              </div>
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="esp-recurso">Profissional (opcional)</label>
                <select
                  class="otz-campo__controle"
                  id="esp-recurso"
                  [value]="recursoId()"
                  [attr.aria-invalid]="erroDe('recurso_id') ? 'true' : null"
                  [attr.aria-describedby]="erroDe('recurso_id') ? 'esp-recurso-erro' : null"
                  (change)="recursoId.set(numero($event))"
                >
                  <option value="0">Qualquer um</option>
                  @for (r of profissionais(); track r.id) {
                    <option [value]="r.id">{{ r.nome }}</option>
                  }
                </select>
                @if (erroDe('recurso_id'); as e) {
                  <p class="otz-campo__erro" role="alert" id="esp-recurso-erro" data-erro-campo data-erro="recurso_id">{{ e }}</p>
                }
              </div>
              @if (podeBuscarConversa()) {
                <fieldset class="otz-campo esp-contato" data-contato-modo>
                  <legend class="otz-campo__rotulo">Contato</legend>
                  <label><input type="radio" name="esp-contato" data-contato="conversa" [checked]="modoDoContato() === 'conversa'" (change)="modoDoContato.set('conversa')" /> Da conversa</label>
                  <label><input type="radio" name="esp-contato" data-contato="novo" [checked]="modoDoContato() === 'novo'" (change)="modoDoContato.set('novo')" /> Contato novo</label>
                </fieldset>
              }
              @if (modoDoContato() === 'conversa') {
                <div class="otz-campo">
                  <label class="otz-campo__rotulo" for="esp-busca">Buscar pelo nome ou telefone</label>
                  <input class="otz-campo__controle" id="esp-busca" type="search" autocomplete="off" data-campo="busca" [value]="busca()" (input)="busca.set(texto($event))" />
                  @if (resultados().length) {
                    <ul class="cal-resultados" data-resultados>
                      @for (c of resultados(); track c.conversa_id) {
                        <li>
                          <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-conversa-resultado [attr.aria-pressed]="conversaId() === c.conversa_id" (click)="escolherConversa(c)">
                            {{ nomeDaConversa(c) }}
                          </button>
                        </li>
                      }
                    </ul>
                  }
                  @if (conversaId() !== null) {
                    <p class="otz-kpi__referencia" data-conversa-escolhida>Escolhida: {{ nome() }}</p>
                  }
                  @if (erroDe('conversa_id'); as e) {
                    <p class="otz-campo__erro" role="alert" data-erro-campo data-erro="conversa_id">{{ e }}</p>
                  }
                </div>
              } @else {
                <div class="otz-campo">
                  <label class="otz-campo__rotulo" for="esp-nome">Nome</label>
                  <input
                    class="otz-campo__controle"
                    id="esp-nome"
                    maxlength="120"
                    [attr.aria-invalid]="erroDe('nome') ? 'true' : null"
                    [attr.aria-describedby]="erroDe('nome') ? 'esp-nome-erro' : null"
                    [value]="nome()"
                    (input)="nome.set(texto($event))"
                  />
                  @if (erroDe('nome'); as e) {
                    <p class="otz-campo__erro" role="alert" id="esp-nome-erro" data-erro-campo data-erro="nome">{{ e }}</p>
                  }
                </div>
                <div class="otz-campo">
                  <label class="otz-campo__rotulo" for="esp-telefone">Telefone</label>
                  <input
                    class="otz-campo__controle"
                    id="esp-telefone"
                    type="tel"
                    inputmode="tel"
                    autocomplete="off"
                    [attr.aria-invalid]="erroDe('telefone') ? 'true' : null"
                    [attr.aria-describedby]="erroDe('telefone') ? 'esp-telefone-erro' : null"
                    [value]="telefone()"
                    (input)="telefone.set(mascarar($event))"
                  />
                  @if (erroDe('telefone'); as e) {
                    <p class="otz-campo__erro" role="alert" id="esp-telefone-erro" data-erro-campo data-erro="telefone">{{ e }}</p>
                  }
                </div>
              }
              <fieldset class="otz-campo esp-dias" data-dias>
                <legend class="otz-campo__rotulo">Dias (vazio: qualquer)</legend>
                <div class="esp-opcoes">
                  @for (d of dias; track d.valor) {
                    <label><input type="checkbox" [attr.data-dia]="d.valor" [checked]="diasEscolhidos().includes(d.valor)" (change)="alternar(diasEscolhidos, d.valor)" /> {{ d.rotulo }}</label>
                  }
                </div>
                @if (erroDe('dias'); as e) {
                  <p class="otz-campo__erro" role="alert" data-erro-campo data-erro="dias">{{ e }}</p>
                }
              </fieldset>
              <fieldset class="otz-campo esp-dias" data-periodos>
                <legend class="otz-campo__rotulo">Períodos (vazio: qualquer)</legend>
                <div class="esp-opcoes">
                  @for (p of periodos; track p.valor) {
                    <label><input type="checkbox" [attr.data-periodo]="p.valor" [checked]="periodosEscolhidos().includes(p.valor)" (change)="alternar(periodosEscolhidos, p.valor)" /> {{ p.rotulo }}</label>
                  }
                </div>
                @if (erroDe('periodos'); as e) {
                  <p class="otz-campo__erro" role="alert" data-erro-campo data-erro="periodos">{{ e }}</p>
                }
              </fieldset>
              <button type="submit" class="otz-botao cliente-alvo" data-incluir-enviar [disabled]="ocupado()">Incluir</button>
            </form>
          </section>
        }

        @for (grupo of porServico(); track grupo.servico) {
          <section class="otz-card" [attr.data-servico]="grupo.servico" aria-label="Lista de espera de {{ grupo.servico }}">
            <h2 class="otz-secao__titulo">{{ grupo.servico }}</h2>
            <div class="otz-tabela-rolagem">
            <table role="table" data-lista-no-celular class="otz-tabela">
              <thead role="rowgroup">
                <tr role="row">
                  <th role="columnheader" scope="col">Contato</th>
                  <th role="columnheader" scope="col">Quer</th>
                  <th role="columnheader" scope="col">Desde</th>
                  <th role="columnheader" scope="col">Situação</th>
                  <th role="columnheader" scope="col"><span class="otz-sr-only">Ações</span></th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                @for (e of grupo.entradas; track e.id) {
                  <tr role="row" data-entrada [attr.data-situacao]="e.situacao">
                    <th role="rowheader" scope="row">{{ e.contato }}</th>
                    <td role="cell" data-rotulo="Quer">
                      {{ e.preferencia || 'qualquer horário' }}
                      @if (e.recurso) {
                        <span class="otz-kpi__referencia" data-profissional> · com {{ e.recurso }}</span>
                      }
                    </td>
                    <td role="cell" data-rotulo="Desde">{{ desde(e) }}</td>
                    <td role="cell" data-rotulo="Situação" data-situacao-texto>
                      @if (e.situacao === 'ofertada') {
                        Ofertado {{ hora(e.ofertado_inicio) }}, vale até {{ horaDe(e.ofertado_ate) }}
                      } @else {
                        Esperando
                      }
                    </td>
                    <td role="cell">
                      @if (podeEditar()) {
                        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-tirar (click)="tirar(e)">Tirar da lista</button>
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
            </div>
          </section>
        } @empty {
          @if (l.ligada) {
            <p class="otz-kpi__referencia" data-vazio>Ninguém na lista de espera.</p>
          }
        }
      } @else if (!erro()) {
        <p class="otz-kpi__referencia" role="status">Carregando…</p>
      }
    }
  `,
})
export class EsperaDaAgendaPage implements OnInit {
  private readonly servico = inject(AgendaService);
  private readonly confirmacao = inject(Confirmacao);
  private readonly eu = inject(EuService);
  private readonly painel = inject(PainelDoClienteService);

  protected readonly dias = DIAS_DA_SEMANA;
  protected readonly periodos = PERIODOS_DO_DIA;
  protected readonly hora = horaDaOferta;
  protected readonly lista = signal<ListaDeEsperaOut | null>(null);
  protected readonly calendario = signal<CalendarioDaAgenda | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly naoEncontrada = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly servicoId = signal(0);
  protected readonly nome = signal('');
  protected readonly telefone = signal('');
  protected readonly recursoId = signal(0);
  protected readonly modoDoContato = signal<'conversa' | 'novo'>('novo');
  protected readonly busca = signal('');
  protected readonly resultados = signal<ConversaAtendimento[]>([]);
  protected readonly conversaId = signal<number | null>(null);
  protected readonly errosDeCampo = signal<Record<string, string>>({});
  protected readonly diasEscolhidos = signal<string[]>([]);
  protected readonly periodosEscolhidos = signal<string[]>([]);

  protected readonly podeEditar = computed(() => this.eu.podeEditar('agenda') && this.painel.painel()?.ver_como?.modo !== 'ver');
  protected readonly servicos = computed(() => this.calendario()?.servicos ?? []);
  protected readonly podeBuscarConversa = computed(() => this.calendario()?.pode_abrir_conversa ?? false);
  // Quem atende o serviço: as pessoas ligadas a ele; sem ligação, qualquer profissional ativo (como o motor da agenda)
  protected readonly profissionais = computed(() => {
    const c = this.calendario();
    const ligados = c?.servicos.find((s) => s.id === this.servicoId())?.recurso_ids ?? [];
    return [...(c?.recursos ?? [])]
      .filter((r) => r.tipo === 'profissional' && r.ativo !== false && (!ligados.length || ligados.includes(r.id)))
      .sort((a, b) => a.ordem - b.ordem || a.id - b.id);
  });
  protected readonly erroDoTelefone = computed(() => (this.modoDoContato() === 'novo' && this.telefone().trim() ? erroDoNumero(this.telefone()) : null));
  protected readonly porServico = computed(() => {
    const grupos = new Map<string, EntradaDaEspera[]>();
    for (const e of this.lista()?.entradas ?? []) grupos.set(e.servico, [...(grupos.get(e.servico) ?? []), e]);
    return [...grupos].map(([servico, entradas]) => ({ servico, entradas }));
  });

  constructor() {
    // A busca da conversa: a mesma rota da marcação à mão (nome sem acento e telefone com ou sem o nono dígito)
    toObservable(this.busca)
      .pipe(
        debounceTime(0),
        distinctUntilChanged(),
        switchMap((b) => (b.trim().length >= 2 ? this.servico.buscarConversas(b.trim()).pipe(catchError(() => of([]))) : of([]))),
        takeUntilDestroyed(inject(DestroyRef)),
      )
      .subscribe((lista) => this.resultados.set(lista));
  }

  ngOnInit(): void {
    void this.carregar();
  }

  protected erroDe(campo: string): string | null {
    return this.errosDeCampo()[campo] ?? null;
  }

  protected mascarar(evento: Event): string {
    const campo = evento.target as HTMLInputElement;
    const valor = mascararTelefone(campo.value);
    campo.value = valor;
    return valor;
  }

  protected nomeDaConversa(c: ConversaAtendimento): string {
    return (c.nome ?? '').trim() || contatoDoWhatsapp(c.jid);
  }

  protected escolherConversa(c: ConversaAtendimento): void {
    this.conversaId.set(c.conversa_id);
    this.nome.set(this.nomeDaConversa(c));
  }

  protected escolherServico(evento: Event): void {
    this.servicoId.set(this.numero(evento));
    // quem não atende o serviço novo sai da escolha
    if (this.recursoId() && !this.profissionais().some((r) => r.id === this.recursoId())) this.recursoId.set(0);
  }

  protected texto(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected numero(evento: Event): number {
    return Number((evento.target as HTMLSelectElement).value) || 0;
  }

  protected alternar(sinal: { update: (f: (v: string[]) => string[]) => void }, valor: string): void {
    sinal.update((atual) => (atual.includes(valor) ? atual.filter((x) => x !== valor) : [...atual, valor]));
  }

  protected desde(e: EntradaDaEspera): string {
    const m = e.criado_em.match(/^(\d{4})-(\d{2})-(\d{2})/);
    return m ? `${m[3]}/${m[2]}` : '';
  }

  protected horaDe(iso: string | null): string {
    const m = iso?.match(/T(\d{2}:\d{2})/);
    return m ? m[1] : '';
  }

  private primeiraLeitura = true;

  // `mantemOErro`: a releitura depois de uma falha (ex.: o 409 ao tirar) não apaga a mensagem que acabou de aparecer
  protected async carregar(mantemOErro = false): Promise<void> {
    if (!mantemOErro) this.erro.set(null);
    try {
      const [lista, calendario] = await Promise.all([firstValueFrom(this.servico.espera()), firstValueFrom(this.servico.calendario())]);
      this.lista.set(lista);
      this.calendario.set(calendario);
      if (this.primeiraLeitura && calendario.pode_abrir_conversa) this.modoDoContato.set('conversa');
      this.primeiraLeitura = false;
    } catch (e) {
      if ((e as { status?: number })?.status === 404) this.naoEncontrada.set(true);
      else if (!mantemOErro) this.erro.set(mensagemErro(e, 'Não foi possível ler a lista de espera. Tente de novo.'));
    }
  }

  protected async incluir(): Promise<void> {
    this.erro.set(null);
    this.aviso.set(null);
    this.errosDeCampo.set({});
    const daConversa = this.modoDoContato() === 'conversa';
    const erros: Record<string, string> = {};
    if (!this.servicoId()) erros['servico_id'] = 'Escolha o serviço.';
    if (daConversa && this.conversaId() === null) erros['conversa_id'] = 'Busque e escolha a conversa do contato.';
    if (!daConversa && !this.nome().trim()) erros['nome'] = 'Digite o nome do contato.';
    if (!daConversa && !this.telefone().trim()) erros['telefone'] = 'Digite o telefone com DDD.';
    else if (!daConversa && this.erroDoTelefone()) erros['telefone'] = this.erroDoTelefone()!;
    if (Object.keys(erros).length) {
      this.errosDeCampo.set(erros);
      return;
    }
    const corpo: EntradaIn = {
      servico_id: this.servicoId(),
      ...(this.recursoId() ? { recurso_id: this.recursoId() } : {}),
      ...(daConversa ? { conversa_id: this.conversaId()! } : { nome: this.nome().trim(), telefone: telefoneParaGravar(this.telefone()) }),
      dias: this.diasEscolhidos(),
      periodos: this.periodosEscolhidos(),
    };
    this.ocupado.set(true);
    try {
      await firstValueFrom(this.servico.incluirNaEspera(corpo));
      this.aviso.set('Pessoa incluída na lista de espera.');
      this.nome.set('');
      this.telefone.set('');
      this.busca.set('');
      this.conversaId.set(null);
      this.recursoId.set(0);
      this.diasEscolhidos.set([]);
      this.periodosEscolhidos.set([]);
      await this.carregar();
    } catch (e) {
      const campos = e instanceof HttpErrorResponse && e.status === 422 ? errosDoServidor(e, 'Valor inválido.') : null;
      if (campos && Object.keys(campos).some((k) => k !== '_')) {
        const { _: geral, ...porCampo } = campos;
        this.errosDeCampo.set(porCampo);
        if (geral) this.erro.set(geral);
      } else {
        this.erro.set(textoDoErro(e, 'Não foi possível incluir na lista. Tente de novo.'));
      }
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async tirar(e: EntradaDaEspera): Promise<void> {
    this.erro.set(null);
    this.aviso.set(null);
    const ok = await firstValueFrom(
      this.confirmacao.perguntar({
        titulo: 'Tirar da lista de espera?',
        mensagem: e.situacao === 'ofertada' ? `${e.contato} já recebeu a oferta de um horário. Se tirar, o horário volta a ficar livre.` : `${e.contato} não receberá mais ofertas.`,
        confirmar: 'Tirar da lista',
        cancelar: 'Voltar',
      }),
    );
    if (!ok) return;
    try {
      await firstValueFrom(this.servico.tirarDaEspera(e.id));
      this.aviso.set('Pessoa tirada da lista de espera.');
      await this.carregar();
    } catch (erro) {
      const status = (erro as { status?: number })?.status;
      this.erro.set(
        status === 409
          ? 'Essa pessoa já aceitou o horário oferecido; o compromisso está marcado.'
          : status === 404
            ? 'Essa pessoa não está mais na lista.'
            : textoDoErro(erro, 'Não foi possível tirar da lista. Tente de novo.'),
      );
      // a lista é relida para refletir o que mudou, sem apagar a mensagem
      await this.carregar(true);
    }
  }
}
