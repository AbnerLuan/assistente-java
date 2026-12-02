import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { mensagemErro } from '../../shared/erro';
import { AgendaConfigService } from './agenda-config.service';
import { AgendaConfigIn, ConfiguracaoDaAgendaOut, ModoDaIa } from './agenda.tipos';
import { EquipeNoWhatsapp } from './equipe-no-whatsapp';
import { AcoesDoPasso, PassoDaAgenda } from './passo-base';
import { LIMITE_DO_TEXTO, conferirModelo, exemploDaConfirmacao, exemploDoLembrete, montarTexto } from './modelo-de-texto';
import { errosDoServidor } from './validacoes-da-agenda';

export const MOTIVO_DE_NAO_LIGAR = 'Para ligar a agenda, cadastre pelo menos um serviço e um horário.';

const MODOS: { valor: ModoDaIa; rotulo: string }[] = [
  { valor: 'marca', rotulo: 'Marcar sozinha' },
  { valor: 'sugere', rotulo: 'Só sugerir; a equipe confirma' },
  { valor: 'desligada', rotulo: 'Não usar a agenda' },
];
const ANTECEDENCIAS: { valor: number; rotulo: string }[] = [
  { valor: 0, rotulo: 'Sem mínimo' },
  { valor: 30, rotulo: '30 minutos' },
  { valor: 60, rotulo: '1 hora' },
  { valor: 120, rotulo: '2 horas' },
  { valor: 240, rotulo: '4 horas' },
  { valor: 1440, rotulo: '1 dia' },
  { valor: 2880, rotulo: '2 dias' },
];
const HORIZONTES = [7, 15, 30, 60, 90];
const LEMBRETES: { valor: number | null; rotulo: string }[] = [
  { valor: null, rotulo: 'Sem lembrete' },
  { valor: 60, rotulo: '1 hora antes' },
  { valor: 120, rotulo: '2 horas antes' },
  { valor: 180, rotulo: '3 horas antes' },
];

// O texto de "Ligar" fica desabilitado enquanto faltar serviço ativo ou faixa no expediente; o motivo aparece junto do botão
export function podeLigar(config: ConfiguracaoDaAgendaOut): boolean {
  const temServico = config.servicos.some((s) => s.ativo);
  const exp = config.agenda.expediente ?? {};
  const temFaixa = (['seg', 'ter', 'qua', 'qui', 'sex', 'sab', 'dom'] as const).some((d) => (exp[d] ?? []).length > 0);
  return temServico && temFaixa;
}

// Passo 4 (spec AG2, DAG2.18): como a IA age e os avisos. No assistente fecha com "Ligar a agenda"; nas abas, "Salvar".
@Component({
  selector: 'app-passo-ia-e-avisos',
  imports: [AcoesDoPasso, EquipeNoWhatsapp],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    <form class="otz-grade" novalidate (submit)="$event.preventDefault(); enviar()" data-form data-passo="ia">
      <section class="otz-card" aria-labelledby="ag-ia">
        <h2 class="otz-secao__titulo" id="ag-ia">Como a IA age</h2>
        <fieldset class="agenda-campos" [disabled]="!editavel()">
          <div class="agenda-opcoes" role="radiogroup" aria-labelledby="ag-ia">
            @for (m of modos; track m.valor) {
              <label class="agenda-opcao">
                <input type="radio" name="ag-modo-ia" [attr.data-modo-ia]="m.valor" [checked]="modoIa() === m.valor" (change)="modoIa.set(m.valor)" />
                <span>{{ m.rotulo }}</span>
              </label>
            }
          </div>

          <div class="agenda-linha">
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ag-antecedencia">Antecedência mínima</label>
              <select class="otz-campo__controle" id="ag-antecedencia" (change)="antecedencia.set(numero($event))">
                @for (a of antecedencias(); track a.valor) {
                  <option [value]="a.valor" [selected]="antecedencia() === a.valor">{{ a.rotulo }}</option>
                }
              </select>
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ag-horizonte">Até quantos dias à frente</label>
              <select class="otz-campo__controle" id="ag-horizonte" (change)="horizonte.set(numero($event))">
                @for (h of horizontes(); track h) {
                  <option [value]="h" [selected]="horizonte() === h">{{ h }} dias</option>
                }
              </select>
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="ag-ofertas">Quantas opções oferecer</label>
              <select class="otz-campo__controle" id="ag-ofertas" (change)="ofertas.set(numero($event))">
                @for (o of opcoesDeOferta; track o) {
                  <option [value]="o" [selected]="ofertas() === o">{{ o }}</option>
                }
              </select>
            </div>
          </div>

          <div class="agenda-opcoes">
            <label class="agenda-opcao">
              <input type="checkbox" data-confirmacao [checked]="pedirConfirmacao()" (change)="pedirConfirmacao.set($any($event.target).checked)" />
              <span>Pedir confirmação na véspera</span>
            </label>
            @if (pedirConfirmacao()) {
              <div class="otz-campo">
                <label class="otz-campo__rotulo" for="ag-confirmacao-hora">Hora da confirmação</label>
                <input
                  class="otz-campo__controle"
                  type="time"
                  id="ag-confirmacao-hora"
                  [value]="confirmacaoHora()"
                  [attr.aria-invalid]="erros()['confirmacao_hora'] ? 'true' : null"
                  [attr.aria-describedby]="erros()['confirmacao_hora'] ? 'ag-confirmacao-hora-erro' : null"
                  (input)="confirmacaoHora.set(valorDe($event))"
                />
                @if (erros()['confirmacao_hora']; as msg) {
                  <p class="otz-campo__erro" id="ag-confirmacao-hora-erro" data-erro-campo>{{ msg }}</p>
                }
              </div>
            }
          </div>

          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="ag-lembrete">Lembrete no dia</label>
            <select class="otz-campo__controle" id="ag-lembrete" (change)="lembrete.set(lembreteDe($event))">
              @for (l of lembretes(); track l.valor) {
                <option [value]="l.valor ?? ''" [selected]="lembrete() === l.valor">{{ l.rotulo }}</option>
              }
            </select>
          </div>

          @if (pedirConfirmacao()) {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="ag-aviso-hora">Hora do aviso à equipe: quem ainda não confirmou</label>
            <input
              class="otz-campo__controle"
              type="time"
              id="ag-aviso-hora"
              data-aviso-hora
              [value]="avisoHora()"
              [attr.aria-invalid]="erros()['aviso_sem_confirmacao_hora'] ? 'true' : null"
              [attr.aria-describedby]="erros()['aviso_sem_confirmacao_hora'] ? 'ag-aviso-hora-erro' : null"
              (input)="avisoHora.set(valorDe($event))"
            />
            @if (erros()['aviso_sem_confirmacao_hora']; as msg) {
              <p class="otz-campo__erro" id="ag-aviso-hora-erro" data-erro-campo>{{ msg }}</p>
            }
          </div>
          }

          <label class="agenda-opcao">
            <input type="checkbox" data-lista-de-espera [checked]="listaDeEspera()" (change)="listaDeEspera.set($any($event.target).checked)" />
            <span>Lista de espera quando não houver horário</span>
          </label>
        </fieldset>
      </section>

      <section class="otz-card" aria-labelledby="ag-textos">
        <h2 class="otz-secao__titulo" id="ag-textos">Mensagens ao contato</h2>
        <p class="otz-kpi__referencia">
          Deixe em branco para usar o texto padrão. Use {{ '{nome}' }}, {{ '{servico}' }}, {{ '{dia}' }}, {{ '{hora}' }}, {{ '{profissional}' }} e {{ '{negocio}' }}; {{ '{dia}' }} e
          {{ '{hora}' }} são obrigatórias.
        </p>
        <fieldset class="agenda-campos" [disabled]="!editavel()">
          <div class="otz-campo" [class.otz-campo--invalido]="erroDoTexto('texto_confirmacao')">
            <label class="otz-campo__rotulo" for="ag-texto-confirmacao">Texto da confirmação (véspera)</label>
            <textarea
              class="otz-campo__controle"
              id="ag-texto-confirmacao"
              data-texto-confirmacao
              rows="3"
              [maxLength]="limite"
              [value]="textoConfirmacao()"
              [attr.aria-invalid]="erroDoTexto('texto_confirmacao') ? 'true' : null"
              [attr.aria-describedby]="erroDoTexto('texto_confirmacao') ? 'ag-texto-confirmacao-ajuda ag-texto-confirmacao-erro' : 'ag-texto-confirmacao-ajuda'"
              (input)="textoConfirmacao.set(valorDe($event))"
            ></textarea>
            <p class="otz-kpi__referencia" id="ag-texto-confirmacao-ajuda">{{ restante(textoConfirmacao()) }} caracteres restantes</p>
            @if (erroDoTexto('texto_confirmacao'); as msg) {
              <p class="otz-campo__erro" id="ag-texto-confirmacao-erro" data-erro-campo>{{ msg }}</p>
            }
            <p class="otz-kpi__referencia" data-previa-confirmacao><strong>Prévia:</strong> {{ previaDaConfirmacao() }}</p>
          </div>

          <div class="otz-campo" [class.otz-campo--invalido]="erroDoTexto('texto_lembrete')">
            <label class="otz-campo__rotulo" for="ag-texto-lembrete">Texto do lembrete (no dia)</label>
            <textarea
              class="otz-campo__controle"
              id="ag-texto-lembrete"
              data-texto-lembrete
              rows="3"
              [maxLength]="limite"
              [value]="textoLembrete()"
              [attr.aria-invalid]="erroDoTexto('texto_lembrete') ? 'true' : null"
              [attr.aria-describedby]="erroDoTexto('texto_lembrete') ? 'ag-texto-lembrete-ajuda ag-texto-lembrete-erro' : 'ag-texto-lembrete-ajuda'"
              (input)="textoLembrete.set(valorDe($event))"
            ></textarea>
            <p class="otz-kpi__referencia" id="ag-texto-lembrete-ajuda">{{ restante(textoLembrete()) }} caracteres restantes</p>
            @if (erroDoTexto('texto_lembrete'); as msg) {
              <p class="otz-campo__erro" id="ag-texto-lembrete-erro" data-erro-campo>{{ msg }}</p>
            }
            <p class="otz-kpi__referencia" data-previa-lembrete><strong>Prévia:</strong> {{ previaDoLembrete() }}</p>
          </div>
        </fieldset>
      </section>

      @if (!guiado()) {
        <!-- Spec AG7: só nas abas, e só carrega ao abrir (não muda o que a tela pede ao servidor ao entrar) -->
        <details class="otz-card" data-equipe-detalhes (toggle)="abriuEquipe.set(true)">
          <summary class="otz-secao__titulo">A equipe pelo WhatsApp</summary>
          @if (abriuEquipe()) {
            <app-equipe-no-whatsapp [editavel]="editavel()" />
          }
        </details>
      }

      @if (erroGeral(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="gravar">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
        </div>
      }
      @if (avisoDeSalvo()) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>Salvo.</span>
        </div>
      }
      @if (guiado() && editavel()) {
        <div class="cliente-acoes">
          @if (!primeiro()) {
            <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-voltar (click)="voltou.emit()">Voltar</button>
          }
          <button
            type="submit"
            class="otz-botao cliente-alvo"
            data-ligar
            [disabled]="salvando() || !ligavel()"
            [attr.aria-describedby]="ligavel() ? null : 'ag-motivo-ligar'"
          >
            {{ salvando() ? 'Ligando…' : 'Ligar a agenda' }}
          </button>
        </div>
        @if (!ligavel()) {
          <p class="otz-kpi__referencia" id="ag-motivo-ligar" data-motivo-ligar>{{ motivo }}</p>
        }
      } @else {
        <app-acoes-do-passo
          [guiado]="false"
          [editavel]="editavel()"
          [salvando]="salvando()"
          [sujo]="sujoAgora()"
          (descartar)="descartar()"
        />
      }
    </form>
  `,
})
export class PassoIaEAvisos extends PassoDaAgenda {
  private readonly servico = inject(AgendaConfigService);

  protected readonly modos = MODOS;
  protected readonly opcoesDeOferta = [1, 2, 3, 4];
  protected readonly motivo = MOTIVO_DE_NAO_LIGAR;
  protected readonly modoIa = signal<ModoDaIa>('marca');
  protected readonly antecedencia = signal(120);
  protected readonly horizonte = signal(30);
  protected readonly ofertas = signal(3);
  protected readonly pedirConfirmacao = signal(true);
  protected readonly confirmacaoHora = signal('17:00');
  protected readonly lembrete = signal<number | null>(null);
  protected readonly listaDeEspera = signal(true);
  protected readonly avisoHora = signal('08:30');
  protected readonly textoConfirmacao = signal('');
  protected readonly textoLembrete = signal('');
  protected readonly limite = LIMITE_DO_TEXTO;
  protected readonly erros = signal<Record<string, string>>({});
  protected readonly abriuEquipe = signal(false);

  // A prévia usa um compromisso de exemplo (nenhum dado de contato real)
  protected readonly previaDaConfirmacao = computed(() => montarTexto(this.textoConfirmacao(), 'confirmacao', exemploDaConfirmacao()));
  protected readonly previaDoLembrete = computed(() => montarTexto(this.textoLembrete(), 'lembrete', exemploDoLembrete()));
  protected readonly ligavel = computed(() => podeLigar(this.config()));
  // O valor gravado fora da lista fixa entra na lista, para a tela não trocar o que está gravado
  protected readonly antecedencias = computed(() => comAtual(ANTECEDENCIAS, this.antecedencia(), (v) => ({ valor: v, rotulo: `${v} minutos` })));
  protected readonly horizontes = computed(() => (HORIZONTES.includes(this.horizonte()) ? HORIZONTES : [...HORIZONTES, this.horizonte()].sort((a, b) => a - b)));
  protected readonly lembretes = computed(() => {
    const v = this.lembrete();
    return v === null || LEMBRETES.some((l) => l.valor === v) ? LEMBRETES : [...LEMBRETES, { valor: v, rotulo: `${v} minutos antes` }];
  });

  protected carregar(config: ConfiguracaoDaAgendaOut): void {
    const a = config.agenda;
    this.modoIa.set(a.modo_ia);
    this.antecedencia.set(a.antecedencia_min);
    this.horizonte.set(a.horizonte_dias);
    this.ofertas.set(a.ofertas);
    this.pedirConfirmacao.set(a.confirmacao_ativa);
    this.confirmacaoHora.set(a.confirmacao_hora || '17:00');
    this.lembrete.set(a.lembrete_min_antes);
    this.listaDeEspera.set(a.lista_de_espera);
    this.avisoHora.set(a.aviso_sem_confirmacao_hora || '08:30');
    this.textoConfirmacao.set(a.texto_confirmacao ?? '');
    this.textoLembrete.set(a.texto_lembrete ?? '');
    this.erros.set({});
  }

  protected fotografiaAtual(): string {
    return JSON.stringify(this.corpo());
  }

  descartar(): void {
    this.carregar(this.config());
    this.fixarGravado();
    this.erroGeral.set(null);
  }

  // Os campos da AG5 só vão no corpo quando mudaram: o que está gravado nunca vira 422 por um campo que a pessoa nem tocou
  private corpo(): AgendaConfigIn {
    const a = this.config().agenda;
    const novos: AgendaConfigIn = {};
    const confirmacao = this.textoConfirmacao().trim() || null;
    const lembrete = this.textoLembrete().trim() || null;
    if (confirmacao !== (a.texto_confirmacao ?? null)) novos.texto_confirmacao = confirmacao;
    if (lembrete !== (a.texto_lembrete ?? null)) novos.texto_lembrete = lembrete;
    if (this.avisoHora() !== (a.aviso_sem_confirmacao_hora || '08:30')) novos.aviso_sem_confirmacao_hora = this.avisoHora();
    return {
      ...novos,
      modo_ia: this.modoIa(),
      antecedencia_min: this.antecedencia(),
      horizonte_dias: this.horizonte(),
      ofertas: this.ofertas(),
      confirmacao_ativa: this.pedirConfirmacao(),
      // Com o aviso desligado a hora nem aparece: vai a que está gravada (uma hora digitada e esquecida não pode virar 422 num campo escondido)
      confirmacao_hora: this.pedirConfirmacao() ? this.confirmacaoHora() : this.config().agenda.confirmacao_hora,
      lembrete_min_antes: this.lembrete(),
      lista_de_espera: this.listaDeEspera(),
    };
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected restante(texto: string): number {
    return LIMITE_DO_TEXTO - Array.from(texto.trim()).length;
  }

  // O erro do texto: o que o servidor disse, senão a conferência local (a mesma regra) para a pessoa ver antes de salvar
  protected erroDoTexto(campo: 'texto_confirmacao' | 'texto_lembrete'): string | null {
    const doServidor = this.erros()[campo];
    if (doServidor) return doServidor;
    const texto = campo === 'texto_confirmacao' ? this.textoConfirmacao() : this.textoLembrete();
    // O texto gravado antes das regras (sem {dia} ou {hora}) não trava o salvamento de outros campos: só se confere o que mudou
    const a = this.config().agenda;
    const gravado = campo === 'texto_confirmacao' ? a.texto_confirmacao : a.texto_lembrete;
    if (gravado != null && texto.trim() === gravado) return null;
    return texto.trim() ? conferirModelo(texto) : null;
  }

  protected numero(evento: Event): number {
    return Number(this.valorDe(evento));
  }

  protected lembreteDe(evento: Event): number | null {
    const v = this.valorDe(evento);
    return v === '' ? null : Number(v);
  }

  protected async gravar(): Promise<boolean> {
    this.erros.set({});
    if (this.pedirConfirmacao() && !/^([01]\d|2[0-3]):[0-5]\d$/.test(this.confirmacaoHora())) {
      this.erros.set({ confirmacao_hora: 'Informe a hora no formato 17:00.' });
      return false;
    }
    if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(this.avisoHora())) {
      this.erros.set({ aviso_sem_confirmacao_hora: 'Informe a hora no formato 08:30.' });
      return false;
    }
    if (this.avisoHora() < '08:00' || this.avisoHora() > '19:59') {
      // Fora da janela de envio (08:00 a 20:00) o aviso nunca sairia
      this.erros.set({ aviso_sem_confirmacao_hora: 'Informe uma hora entre 08:00 e 19:59, dentro da janela de envio.' });
      return false;
    }
    const local = { texto_confirmacao: this.erroDoTexto('texto_confirmacao'), texto_lembrete: this.erroDoTexto('texto_lembrete') };
    if (local.texto_confirmacao || local.texto_lembrete) {
      this.erros.set(Object.fromEntries(Object.entries(local).filter(([, msg]) => msg)) as Record<string, string>);
      return false;
    }
    try {
      if (this.alteracoesPendentes()) await firstValueFrom(this.servico.gravar(this.corpo()));
      if (this.guiado()) {
        await firstValueFrom(this.servico.ligar());
      }
      return true;
    } catch (e) {
      const erros = errosDoServidor(e, mensagemErro(e, 'Não foi possível salvar. Tente de novo.'));
      const proprios: Record<string, string> = {};
      const gerais: string[] = [];
      for (const [campo, msg] of Object.entries(erros)) {
        if (campo === 'confirmacao_hora' && this.pedirConfirmacao()) proprios[campo] = msg;
        else if (['aviso_sem_confirmacao_hora', 'texto_confirmacao', 'texto_lembrete'].includes(campo)) proprios[campo] = msg;
        else gerais.push(msg);
      }
      this.erros.set(proprios);
      if (gerais.length) this.erroGeral.set(gerais.join(' '));
      return false;
    }
  }
}

function comAtual<T extends { valor: number }>(lista: T[], atual: number, novo: (v: number) => T): T[] {
  return lista.some((x) => x.valor === atual) ? lista : [...lista, novo(atual)].sort((a, b) => a.valor - b.valor);
}
