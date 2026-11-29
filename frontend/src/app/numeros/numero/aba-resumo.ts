import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ROTULO_STATUS } from '../numeros.service';
import { MODO_CURTO, NumeroContexto, RAIZ_DO_NUMERO } from './numero-contexto';
import { ROTULO_HORARIO, textoDoMotivo } from './motivo-ia';

interface ItemFaltando {
  chave: string;
  texto: string;
  // Aba onde se resolve; sem ela, só o servidor resolve
  aba?: string;
}

// Spec 38, D8: o estado completo do número e o que falta configurar, com link para a aba certa.
@Component({
  selector: 'app-aba-resumo',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './aba.css',
  template: `
    <section class="otz-card" aria-labelledby="resumo-titulo-estado">
      <div class="otz-secao__cabecalho">
        <h3 class="otz-secao__titulo" id="resumo-titulo-estado">Estado do número</h3>
      </div>
      <dl class="aba__glossario" data-estado-completo>
        <div>
          <dt>Conexão</dt>
          <dd data-resumo="conexao">{{ conexao() }}</dd>
        </div>
        <div>
          <dt>Ouvido</dt>
          <dd data-resumo="ativo">{{ ctx.numero()?.ativo === false ? 'Inativo' : ctx.numero() ? 'Ativo' : '—' }}</dd>
        </div>
        @if (ctx.config(); as c) {
          <div>
            <dt>Quem responde</dt>
            <dd data-resumo="modo">{{ c.papel === 'comandos' ? 'Número de comandos' : modos[c.modo] }}</dd>
          </div>
        }
        @if (ctx.resumo(); as r) {
          <div>
            <dt>Horário agora</dt>
            <dd data-resumo="horario">{{ horarios[r.horario] }}</dd>
          </div>
          <div>
            <dt>Grupo da equipe</dt>
            <dd data-resumo="grupo">{{ r.grupo_configurado ? 'Configurado' : 'Sem grupo' }}</dd>
          </div>
          <div>
            <dt>Esperando a equipe</dt>
            <dd data-resumo="aguardando">{{ r.aguardando }}</dd>
          </div>
          <div>
            <dt>Sugestões sem avaliação</dt>
            <dd data-resumo="sugestoes">{{ r.sugestoes_sem_avaliacao }}</dd>
          </div>
          <div>
            <dt>A IA responde agora?</dt>
            <dd data-resumo="ia">{{ ctx.motivo() ? texto(ctx.motivo()!) : '—' }}</dd>
          </div>
        }
      </dl>
    </section>

    <section class="otz-card" aria-labelledby="resumo-titulo-falta">
      <div class="otz-secao__cabecalho">
        <h3 class="otz-secao__titulo" id="resumo-titulo-falta">O que falta configurar</h3>
      </div>
      @if (!pronto()) {
        <p class="aba__nota" aria-busy="true">Carregando…</p>
      } @else if (!faltando().length && ctx.podeVerConfig()) {
        <div class="otz-mensagem otz-mensagem--info" role="status" data-tudo-configurado>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>Tudo configurado</span>
        </div>
      } @else {
        <ul class="aba__lista" data-faltando>
          @for (item of faltando(); track item.chave) {
            <li [attr.data-item]="item.chave">
              {{ item.texto }}
              @if (item.aba) {
                <a [routerLink]="[raiz, ctx.numeroId(), item.aba]">Resolver</a>
              }
            </li>
          }
        </ul>
      }
      @if (pronto() && !ctx.podeVerConfig()) {
        <!-- Sem a configuração o painel não sabe o modo, o horário nem o grupo: não afirma que está tudo certo -->
        <div class="otz-mensagem otz-mensagem--alerta" role="status" data-sem-config>
          <i class="pi pi-lock" aria-hidden="true"></i>
          <span>Sem acesso à configuração deste número: não dá para avaliar o modo, o horário e o grupo.</span>
        </div>
      }
    </section>
  `,
})
export class AbaResumo {
  protected readonly ctx = inject(NumeroContexto);
  protected readonly raiz = inject(RAIZ_DO_NUMERO);
  protected readonly modos = MODO_CURTO;
  protected readonly horarios = ROTULO_HORARIO;
  protected readonly texto = (m: Parameters<typeof textoDoMotivo>[0]) => textoDoMotivo(m, this.ctx.config()?.carencia_s);

  // O número da lista (conexão) e, com permissão, a configuração: sem nenhum dos dois não há o que conferir.
  protected readonly pronto = computed(() =>
    this.ctx.podeVerConfig() ? this.ctx.config() !== null : this.ctx.numero() !== null,
  );

  protected readonly conexao = computed(() => {
    const n = this.ctx.numero();
    return n ? (Object.hasOwn(ROTULO_STATUS, n.status) ? ROTULO_STATUS[n.status] : n.status) : '—';
  });

  protected readonly faltando = computed<ItemFaltando[]>(() => {
    const itens: ItemFaltando[] = [];
    const n = this.ctx.numero();
    const c = this.ctx.config();
    if (n && !n.ativo) {
      itens.push({ chave: 'ativo', texto: 'O número está desativado: o sistema ignora o que chega por ele.', aba: 'conexao' });
    }
    if (n && n.status !== 'conectado') {
      itens.push({ chave: 'conexao', texto: 'O número não está conectado.', aba: 'conexao' });
    }
    if (!c) return itens;
    if (c.papel !== 'comandos') {
      if (c.modo === 'desligado') {
        itens.push({ chave: 'modo', texto: 'O modo está Desligado: a IA não responde.', aba: 'quem-responde' });
      }
      if (c.modo === 'so_fora_do_horario' && this.ctx.semHorarioNoModo()) {
        itens.push({
          chave: 'horario',
          texto: 'Sem horário cadastrado: a IA responde a qualquer hora.',
          aba: 'horario',
        });
      }
      if (this.ctx.semGrupoNoModo()) {
        itens.push({
          chave: 'grupo',
          texto: 'Sem grupo interno: as transferências só aparecem no painel.',
          aba: 'equipe',
        });
      }
      if (c.modo !== 'desligado' && !this.ctx.provedorConfigurado()) {
        itens.push({
          chave: 'ia-servidor',
          texto: this.ctx.nuvem()
            ? 'A IA na nuvem não está configurada no servidor: peça ao administrador.'
            : 'O endpoint da empresa não está configurado no servidor: peça ao administrador.',
        });
      }
    }
    return itens;
  });
}
