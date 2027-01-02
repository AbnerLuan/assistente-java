import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { mensagemErro } from '../../shared/erro';
import { NumerosService } from '../../numeros/numeros.service';
import { SeletorDeNumero } from '../seletor-de-numero';
import { mascararTelefone } from '../mascara-do-telefone';

const BASE = '/api/cliente/agenda';

export interface AvisosDaAgendaOut {
  avisos: Record<string, boolean>;
  resumo_hora: string;
  grupo_sem_prefixo: boolean;
  telefones: TelefoneDoDono[];
}
export interface TelefoneDoDono {
  id: number;
  telefone: string;
  opera: boolean;
}
export interface GrupoDoNumero {
  jid: string;
  nome?: string;
}

// Spec AG7 (DG7.8 a DG7.11): os avisos ligados e a hora do resumo, os telefones do dono e o grupo da equipe de cada número.
export const AVISOS: { chave: string; rotulo: string }[] = [
  { chave: 'marcado_ia', rotulo: 'A IA marcou um horário' },
  { chave: 'remarcado_ia', rotulo: 'A IA remarcou' },
  { chave: 'cancelado_ia', rotulo: 'A IA cancelou' },
  { chave: 'pendente', rotulo: 'Há um horário esperando aprovação' },
  { chave: 'espera', rotulo: 'Vagou um horário para a lista de espera' },
  { chave: 'resumo', rotulo: 'Resumo da manhã' },
  { chave: 'sem_confirmacao', rotulo: 'Quem ainda não confirmou' },
];
export const GRUPO_FORA_DA_LISTA = 'Esse grupo não está entre os grupos deste número. Escolha outro.';
export const GRUPOS_INDISPONIVEIS = 'Não foi possível ler os grupos: o número está desconectado ou fora do ar.';
export const HORA_VALIDA = /^([01]\d|2[0-3]):[0-5]\d$/;

@Component({
  selector: 'app-equipe-no-whatsapp',
  imports: [SeletorDeNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    <div data-equipe-whatsapp>
      <p class="otz-kpi__referencia">
        @if (semPrefixo()) {
          No grupo da equipe, é só escrever ou mandar um áudio para consultar e alterar a agenda.
        } @else {
          No grupo da equipe, escreva "agenda" no começo da mensagem para consultar e alterar a agenda.
        }
        Os avisos de transferência também vão para esse grupo.
        As mudanças desta seção são salvas na hora.
      </p>

      <fieldset class="agenda-campos" [disabled]="!editavel()">
        <app-seletor-de-numero [numeros]="numeros.lista()" [valor]="numeroId()" idDoCampo="ag-equipe-numero" (escolher)="escolher($event)" />
        <p class="otz-kpi__referencia" data-passo-a-passo>
          @if (!carregandoGrupos() && !grupos().length && !erroGrupo()) {
            <strong>Este número ainda não participa de nenhum grupo.</strong>
          }
          Crie um grupo com o número do negócio e quem cuida da agenda, depois escolha aqui.
        </p>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="ag-equipe-grupo">Grupo da equipe</label>
          <select class="otz-campo__controle" id="ag-equipe-grupo" data-grupo [attr.aria-describedby]="erroGrupo() ? 'ag-equipe-grupo-erro' : null"
                  [attr.aria-invalid]="erroGrupo() ? 'true' : null" (change)="gravarGrupo($event)">
            <option value="" [selected]="!grupo()">Nenhum</option>
            @for (g of grupos(); track g.jid) {
              <option [value]="g.jid" [selected]="grupo() === g.jid">{{ g.nome || 'Grupo sem nome' }}</option>
            }
          </select>
        </div>
        @if (erroGrupo(); as mensagem) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" id="ag-equipe-grupo-erro" data-erro="grupo"><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span></div>
        }
        @if (salvoGrupo()) {
          <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo="grupo"><i class="pi pi-check-circle" aria-hidden="true"></i><span>Salvo.</span></div>
        }
      </fieldset>

      <fieldset class="agenda-campos" [disabled]="!editavel()">
        <label class="agenda-opcao">
          <input type="checkbox" data-sem-prefixo [checked]="semPrefixo()" [disabled]="salvando()" (change)="gravarSemPrefixo($event)" />
          <span>No grupo, não precisa começar com "agenda"</span>
        </label>
        <p class="otz-kpi__referencia" data-aviso-do-grupo>
          Todas as pessoas do grupo comandam a agenda: deixe nele só quem é de confiança. Com essa opção ligada, toda mensagem e áudio do grupo é lido pela assistente.
        </p>
        @if (erroSemPrefixo(); as mensagem) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="sem-prefixo"><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span></div>
        }
      </fieldset>

      <h3 class="otz-secao__titulo">O que pedir</h3>
      <ul class="otz-kpi__referencia" data-exemplos>
        <li>"como está quinta?"</li>
        <li>"passa a Ana para sexta às 10h"</li>
        <li>"avisa quem tem horário amanhã que vamos abrir às 10h"</li>
      </ul>
      <p class="otz-kpi__referencia">Vale por texto ou áudio. Nada é enviado a um cliente sem você responder "sim".</p>

      <h3 class="otz-secao__titulo">Avisos</h3>
      <fieldset class="agenda-campos" [disabled]="!editavel()">
        <div class="agenda-opcoes">
          @for (a of avisosDisponiveis; track a.chave) {
            <label class="agenda-opcao">
              <input type="checkbox" [attr.data-aviso]="a.chave" [checked]="ligado(a.chave)" (change)="alternar(a.chave, $any($event.target).checked)" />
              <span>{{ a.rotulo }}</span>
            </label>
          }
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="ag-resumo-hora">Hora do resumo da manhã</label>
          <input class="otz-campo__controle" type="time" id="ag-resumo-hora" data-resumo-hora [value]="resumoHora()" [attr.aria-describedby]="erroAvisos() ? 'ag-resumo-hora-erro' : null"
                 [attr.aria-invalid]="erroAvisos() ? 'true' : null" (input)="resumoHora.set(valorDe($event))" />
        </div>
        @if (erroAvisos(); as mensagem) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" id="ag-resumo-hora-erro" data-erro="avisos"><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span></div>
        }
        <button type="button" class="otz-botao cliente-alvo" data-salvar-avisos [disabled]="salvando()" (click)="salvarAvisos()">Salvar avisos</button>
        @if (salvoAvisos()) {
          <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo="avisos"><i class="pi pi-check-circle" aria-hidden="true"></i><span>Salvo.</span></div>
        }
      </fieldset>

      <h3 class="otz-secao__titulo">Telefones do dono</h3>
      <p class="otz-kpi__referencia">Recebem o resumo e os avisos no WhatsApp, das 08:00 às 20:00. Estes números não recebem respostas da IA.</p>
      <p class="otz-kpi__referencia">Quem pode comandar a agenda conversa direto com o número do negócio, por texto ou áudio, para consultar, alterar e mandar recados.</p>
      <ul class="agenda-lista" data-telefones>
        @for (t of telefones(); track t.id) {
          <li class="agenda-item">
            <span>{{ formatar(t.telefone) }}</span>
            <label class="agenda-opcao">
              <input type="checkbox" [attr.data-opera]="t.id" [checked]="t.opera" [disabled]="!editavel() || salvando()" (change)="gravarOpera(t.id, $event)" />
              <span>Pode comandar a agenda</span>
            </label>
            <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" [attr.data-remover]="t.id" [disabled]="!editavel()" (click)="remover(t.id)">Remover</button>
          </li>
        }
      </ul>
      @if (telefones().length < 3) {
        <fieldset class="agenda-campos" [disabled]="!editavel()">
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="ag-telefone">Novo telefone (com DDD)</label>
            <input class="otz-campo__controle" id="ag-telefone" data-telefone inputmode="tel" [value]="novoTelefone()" [attr.aria-describedby]="erroTelefones() ? 'ag-telefone-erro' : null"
                   (input)="novoTelefone.set(valorDe($event))" />
          </div>
          <button type="button" class="otz-botao cliente-alvo" data-adicionar [disabled]="salvando() || !novoTelefone().trim()" (click)="adicionar()">Adicionar</button>
        </fieldset>
      }
      @if (erroTelefones(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" id="ag-telefone-erro" data-erro="telefones"><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span></div>
      }
      @if (salvoTelefones()) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo="telefones"><i class="pi pi-check-circle" aria-hidden="true"></i><span>Salvo.</span></div>
      }
    </div>
  `,
})
export class EquipeNoWhatsapp implements OnInit {
  private readonly http = inject(HttpClient);
  protected readonly numeros = inject(NumerosService);
  readonly editavel = input(true);

  protected readonly avisosDisponiveis = AVISOS;
  protected readonly escolhido = signal<number | null>(null);
  protected readonly numeroId = computed(() => {
    const lista = this.numeros.lista();
    const id = this.escolhido();
    return id !== null && lista.some((n) => n.id === id) ? id : (lista[0]?.id ?? null);
  });
  protected readonly grupos = signal<GrupoDoNumero[]>([]);
  protected readonly grupo = signal<string | null>(null);
  protected readonly carregandoGrupos = signal(true);
  protected readonly avisos = signal<Record<string, boolean>>({});
  protected readonly resumoHora = signal('07:30');
  protected readonly telefones = signal<TelefoneDoDono[]>([]);
  protected readonly semPrefixo = signal(false);
  protected readonly erroSemPrefixo = signal<string | null>(null);
  protected readonly novoTelefone = signal('');
  protected readonly salvando = signal(false);
  protected readonly erroGrupo = signal<string | null>(null);
  protected readonly erroAvisos = signal<string | null>(null);
  protected readonly erroTelefones = signal<string | null>(null);
  protected readonly salvoGrupo = signal(false);
  protected readonly salvoAvisos = signal(false);
  protected readonly salvoTelefones = signal(false);
  private cargaDosGrupos = 0;

  ngOnInit(): void {
    if (!this.numeros.lista().length) this.numeros.carregar();
    void this.carregarAvisos();
    void this.carregarGrupos();
  }

  protected ligado(chave: string): boolean {
    return this.avisos()[chave] !== false;
  }

  protected alternar(chave: string, ligado: boolean): void {
    this.avisos.update((a) => ({ ...a, [chave]: ligado }));
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  // O telefone guardado vem com o 55 na frente; a tela mostra como o resto do painel: (42) 99999-8888.
  protected formatar(telefone: string): string {
    const d = telefone.replace(/\D/g, '');
    return d.startsWith('55') && (d.length === 12 || d.length === 13) ? mascararTelefone(d.slice(2)) : telefone;
  }

  protected escolher(id: number | null): void {
    this.escolhido.set(id);
    void this.carregarGrupos();
  }

  private async carregarAvisos(): Promise<void> {
    try {
      this.aplicar(await firstValueFrom(this.http.get<AvisosDaAgendaOut>(`${BASE}/avisos`)));
    } catch (e) {
      this.erroAvisos.set(mensagemDoCampo(e, 'Não foi possível carregar os avisos.'));
    }
  }

  private aplicar(v: AvisosDaAgendaOut): void {
    this.avisos.set(v.avisos);
    this.resumoHora.set(v.resumo_hora);
    this.telefones.set(v.telefones);
    this.semPrefixo.set(v.grupo_sem_prefixo);
  }

  private async carregarGrupos(): Promise<void> {
    const id = this.numeroId();
    if (id === null) return;
    // Trocar de número começa do zero: nada do número anterior fica na tela, e a resposta de uma carga antiga é descartada.
    const carga = ++this.cargaDosGrupos;
    this.grupos.set([]);
    this.grupo.set(null);
    this.erroGrupo.set(null);
    this.salvoGrupo.set(false);
    this.carregandoGrupos.set(true);
    try {
      const lista = await firstValueFrom(this.http.get<GrupoDoNumero[]>(`${BASE}/numeros/${id}/grupos`));
      if (carga !== this.cargaDosGrupos) return;
      this.grupos.set(lista);
      const atual = await firstValueFrom(this.http.get<{ grupo_jid: string | null }>(`${BASE}/numeros/${id}/grupo`));
      if (carga !== this.cargaDosGrupos) return;
      this.grupo.set(atual.grupo_jid);
    } catch (e) {
      if (carga !== this.cargaDosGrupos) return;
      this.erroGrupo.set(e instanceof HttpErrorResponse && e.status === 502 ? GRUPOS_INDISPONIVEIS : mensagemDoCampo(e, 'Não foi possível carregar os grupos.'));
    } finally {
      if (carga === this.cargaDosGrupos) this.carregandoGrupos.set(false);
    }
  }

  protected async gravarGrupo(evento: Event): Promise<void> {
    const select = evento.target as HTMLSelectElement;
    const jid = select.value;
    const id = this.numeroId();
    if (id === null) return;
    this.erroGrupo.set(null);
    this.salvoGrupo.set(false);
    this.salvando.set(true);
    try {
      await firstValueFrom(this.http.put(`${BASE}/numeros/${id}/grupo`, { grupo_jid: jid || null }));
      this.grupo.set(jid || null);
      this.salvoGrupo.set(true);
    } catch (e) {
      // O select volta ao que está salvo: a tela nunca mostra uma escolha que o servidor recusou.
      select.value = this.grupo() ?? '';
      this.erroGrupo.set(e instanceof HttpErrorResponse && e.status === 422 ? GRUPO_FORA_DA_LISTA : mensagemDoCampo(e, 'Não foi possível salvar. Tente de novo.'));
    } finally {
      this.salvando.set(false);
    }
  }

  // Grava só este campo: as caixas de avisos ainda não salvas ficam como a pessoa deixou.
  protected async gravarSemPrefixo(evento: Event): Promise<void> {
    const caixa = evento.target as HTMLInputElement;
    const ligado = caixa.checked;
    this.erroSemPrefixo.set(null);
    this.salvando.set(true);
    try {
      await firstValueFrom(this.http.put(`${BASE}/avisos`, { grupo_sem_prefixo: ligado }));
      this.semPrefixo.set(ligado);
    } catch (e) {
      caixa.checked = this.semPrefixo();
      this.erroSemPrefixo.set(mensagemDoCampo(e, 'Não foi possível salvar. Tente de novo.'));
    } finally {
      this.salvando.set(false);
    }
  }

  protected async gravarOpera(id: number, evento: Event): Promise<void> {
    const caixa = evento.target as HTMLInputElement;
    const opera = caixa.checked;
    await this.agirNosTelefones(async () => {
      try {
        await firstValueFrom(this.http.put(`${BASE}/avisos/telefones/${id}`, { opera }));
      } catch (e) {
        caixa.checked = !opera;
        throw e;
      }
      this.telefones.update((lista) => lista.map((t) => (t.id === id ? { ...t, opera } : t)));
    });
  }

  protected async salvarAvisos(): Promise<void> {
    this.erroAvisos.set(null);
    this.salvoAvisos.set(false);
    if (!HORA_VALIDA.test(this.resumoHora())) {
      this.erroAvisos.set('Informe a hora do resumo no formato 07:30.');
      return;
    }
    this.salvando.set(true);
    try {
      this.aplicar(await firstValueFrom(this.http.put<AvisosDaAgendaOut>(`${BASE}/avisos`, { avisos: this.avisos(), resumo_hora: this.resumoHora() })));
      this.salvoAvisos.set(true);
    } catch (e) {
      this.erroAvisos.set(mensagemDoCampo(e, 'Não foi possível salvar. Tente de novo.'));
    } finally {
      this.salvando.set(false);
    }
  }

  protected async adicionar(): Promise<void> {
    await this.agirNosTelefones(async () => {
      await firstValueFrom(this.http.post(`${BASE}/avisos/telefones`, { telefone: this.novoTelefone().trim() }));
      this.novoTelefone.set('');
      await this.carregarAvisos();
    });
  }

  protected async remover(id: number): Promise<void> {
    await this.agirNosTelefones(async () => {
      await firstValueFrom(this.http.delete(`${BASE}/avisos/telefones/${id}`));
      await this.carregarAvisos();
    });
  }

  private async agirNosTelefones(acao: () => Promise<void>): Promise<void> {
    this.erroTelefones.set(null);
    this.salvoTelefones.set(false);
    this.salvando.set(true);
    try {
      await acao();
      this.salvoTelefones.set(true);
    } catch (e) {
      this.erroTelefones.set(mensagemDoCampo(e, 'Não foi possível salvar. Tente de novo.'));
    } finally {
      this.salvando.set(false);
    }
  }
}

// O 422 de campo sai só com a mensagem (o nome interno do campo, como "resumo_hora", não diz nada à pessoa); o resto segue o texto padrão do painel.
export function mensagemDoCampo(erro: unknown, padrao: string): string {
  if (erro instanceof HttpErrorResponse && erro.status === 422) {
    const detalhe = (erro.error as { detail?: unknown } | null)?.detail;
    if (Array.isArray(detalhe)) {
      const textos = detalhe
        .map((i) => (i && typeof i === 'object' ? (i as { msg?: unknown }).msg : i))
        .filter((m): m is string => typeof m === 'string' && m.trim() !== '')
        .map((m) => m.charAt(0).toUpperCase() + m.slice(1));
      if (textos.length) return textos.join(' ');
    }
  }
  return mensagemErro(erro, padrao);
}
