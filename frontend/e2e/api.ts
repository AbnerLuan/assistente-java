// A API do painel inteira simulada com page.route: dados de exemplo, nenhuma rede, nenhum backend. Pedido sem simulação devolve lista vazia (GET) ou {} (o resto) e fica
// registrado em `semSimulacao`, para o teste mostrar o que faltou.
import type { Page, Route } from '@playwright/test';
import { DOCUMENTACAO_DE_EXEMPLO, exemplo } from './dados/exemplos';
import { mensagensDeExemplo } from './dados/mensagens';

export type TemaDoCliente = 'deu-retorno' | 'deu-retorno-escuro' | 'otimiza';

export interface Cenario {
  painel: 'cliente' | 'equipe';
  // O tema do painel do cliente (identidade) ou da equipe (/api/equipe/tema)
  tema: TemaDoCliente;
  perfil?: 'ATENDIMENTO' | 'PESSOAL';
  // Painel do cliente aberto pela equipe ("ver como")
  verComo?: boolean;
  // Quantas mensagens a conversa 1 traz de uma vez, e quantas ficam para trás ("Ver mensagens anteriores")
  mensagens?: number;
  anteriores?: number;
  // O menu do cliente que o servidor devolve (padrão: o completo) e a faixa de uso da IA acima do conteúdo ('alto' liga a faixa de aviso)
  menu?: string[];
  uso?: 'normal' | 'alto';
  // Um número desconectado liga a faixa "Reconectar" e o aviso no topo do painel do cliente
  numeroDesconectado?: boolean;
  // O número 1 é o de comandos (só nele existe a aba Comandos da página do número)
  numeroDeComandos?: boolean;
  // Spec X, lote 2: a ativação feita pela equipe. 'sem-whatsapp': só o cadastro aprovado; 'andamento': a equipe conferiu os serviços e marcou a conversa; 'acompanhada': número
  // conectado em modo acompanhado. Sem a chave, o painel é o de uma conta já ativa (sem a lista).
  ativacao?: 'sem-whatsapp' | 'andamento' | 'acompanhada';
  // Spec X, lote 3: o estado da IA do número 1 ('pausada' ou 'acompanhada', com o término daqui a 5 dias); sem a chave, a IA responde
  estadoDaIa?: 'pausada' | 'acompanhada';
  // Spec X, lote 3: o estado da retomada na configuração do cliente (padrão: ligada); 'sem' devolve retomada nula
  retomada?: 'ligada' | 'pausada' | 'desligada' | 'sem';
  // O cartão do teste do Plano: sem ou com a assinatura ligada no Asaas (sem a chave, a rota responde 404 como antes)
  cobranca?: 'teste-sem-asaas' | 'teste-com-asaas';
  // A pessoa do painel do cliente é o responsável (padrão) ou outra pessoa da clínica
  responsavel?: boolean;
}

type EtapaDeExemplo = { etapa: string; estado: 'falta' | 'andamento' | 'feito'; marcada_para?: string };

function etapasDaAtivacao(modo: NonNullable<Cenario['ativacao']>): EtapaDeExemplo[] {
  // 14:30 no horário de Brasília, qualquer que seja o fuso de quem roda o teste (o runner da esteira é UTC)
  const dia = new Date(Date.now() + 2 * 86_400_000).toISOString().slice(0, 10);
  const conversa = new Date(`${dia}T14:30:00-03:00`);
  const feito = (etapa: string): EtapaDeExemplo => ({ etapa, estado: 'feito' });
  const falta = (etapa: string): EtapaDeExemplo => ({ etapa, estado: 'falta' });
  if (modo === 'acompanhada')
    return [feito('cadastro_aprovado'), feito('servicos_conferidos'), feito('conversa_de_ativacao'), feito('whatsapp_conectado'), { etapa: 'primeira_semana_acompanhada', estado: 'andamento' }, falta('ia_respondendo')];
  if (modo === 'andamento')
    return [feito('cadastro_aprovado'), feito('servicos_conferidos'), { etapa: 'conversa_de_ativacao', estado: 'andamento', marcada_para: conversa.toISOString() }, falta('whatsapp_conectado'), falta('primeira_semana_acompanhada'), falta('ia_respondendo')];
  return [feito('cadastro_aprovado'), falta('servicos_conferidos'), falta('conversa_de_ativacao'), falta('whatsapp_conectado'), falta('primeira_semana_acompanhada'), falta('ia_respondendo')];
}

function iaPorNumero(estado: Cenario['estadoDaIa']): unknown[] {
  const base = { numero_id: 1, apelido: 'Recepção', principal: true, conexao: 'conectado', com_servicos: true };
  if (estado === 'pausada') return [{ ...base, responde: false, motivo: 'desligado', frase: 'Não: a IA está pausada' }];
  if (estado === 'acompanhada') return [{ ...base, responde: false, motivo: 'sombra', frase: 'Não: a IA sugere, a equipe acompanha' }];
  return [];
}

function cobrancaDeExemplo(modo: NonNullable<Cenario['cobranca']>) {
  const fim = new Date(Date.now() + 9 * 86_400_000).toISOString().slice(0, 10);
  const proximo = new Date(Date.now() + 10 * 86_400_000).toISOString().slice(0, 10);
  return { estado: 'teste', teste_ate: fim, dias_de_atraso: 0, suspensao_em: null, cortesia: false, cobranca_ativa: modo === 'teste-com-asaas', plano: 'Essencial', valor_centavos: 29700, proximo_vencimento: proximo, reajuste_em: null, reajuste_valor_centavos: null, condicao_ate: null, link_pagamento: null, historico: [] };
}

const FUNCOES = [
  'numeros', 'conversas', 'agentes', 'servicos', 'custos', 'admins_whatsapp', 'atendimento_indicadores', 'atendimento_conversas', 'atendimento_envio',
  'atendimento_envio_massa', 'atendimento_fila', 'atendimento_sombra', 'atendimento_config', 'atendimento_bloqueios', 'atendimento_exclusao',
  'atendimento_integracao', 'atendimento_assistente', 'cliente_config', 'cliente_equipe', 'cliente_relatorio', 'agenda', 'logs',
];

const AGORA = () => new Date().toISOString();
const MENU = ['inicio', 'indicadores', 'conversas', 'esperando', 'agenda', 'configurar', 'whatsapp', 'relatorios', 'envio-em-massa', 'equipe', 'plano', 'ajuda', 'conta'];

function json(rota: Route, corpo: unknown, status = 200): Promise<void> {
  return rota.fulfill({ status, contentType: 'application/json', body: JSON.stringify(corpo) });
}

function conversa(id: number, nome: string, estado: 'ia' | 'humano' | 'silenciada' = 'ia') {
  return {
    conversa_id: id,
    numero_id: 1,
    numero_apelido: 'Recepção',
    jid: `55119999000${id}@s.whatsapp.net`,
    nome,
    estado,
    ultimo_cliente_em: AGORA(),
    ultimo_humano_em: null,
    ultima_mensagem_em: AGORA(),
    aguardando_humano_desde: estado === 'humano' ? AGORA() : null,
    bloqueado: false,
    ia_desligada: false,
    ultima_mensagem: 'Combinado, quinta-feira às 9h30. Até lá!',
    nao_lida: id === 2,
  };
}

const CONVERSAS = [conversa(1, 'Paula Exemplo'), conversa(2, 'Carlos Exemplo', 'humano'), conversa(3, 'Marta Exemplo', 'silenciada')];

export function simularApi(pagina: Page, cenario: Cenario): { semSimulacao: Set<string> } {
  const semSimulacao = new Set<string>();
  const perfil = cenario.perfil ?? 'ATENDIMENTO';
  const total = cenario.mensagens ?? 45;
  const anteriores = cenario.anteriores ?? 0;
  const todas = mensagensDeExemplo(total + anteriores, 1000);
  const recentes = todas.slice(anteriores);

  pagina.route('**/api/**', async (rota) => {
    const pedido = rota.request();
    const url = new URL(pedido.url());
    const caminho = url.pathname;
    const metodo = pedido.method();

    if (metodo !== 'GET') return json(rota, caminho.endsWith('/acesso') ? { token: 'x', expira_em: new Date(Date.now() + 3_600_000).toISOString(), cliente_id: 1, modo: 'editar' } : {});

    if (caminho === '/api/eu')
      return json(rota, cenario.painel === 'equipe'
        ? { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, perfil, permissoes: {}, funcoes: [] }
        : { tipo: 'usuario', id: 7, login: 'paula', nome: 'Paula Exemplo', trocar_senha: false, perfil, permissoes: Object.fromEntries(FUNCOES.map((f) => [f, 'editar'])) });
    if (caminho === '/api/status')
      return json(rota, { evolution: { estado: perfil === 'PESSOAL' ? 'open' : null }, conversas: { total: 3, autorizadas: 2, pendentes: 1 }, ultima_mensagem_em: AGORA(), perfil, outro_painel: false, numeros: { conectados: 1, ativos: 1 }, recursos: { suporte: true } });
    if (caminho === '/api/equipe/tema') return json(rota, { tema: cenario.tema });
    if (caminho === '/api/cliente/identidade') return json(rota, { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false, tema: cenario.tema });
    if (caminho === '/api/cliente/painel')
      return json(rota, cenario.painel === 'equipe'
        ? { modo: 'operacao', cliente: null, responsavel: false, ver_como: null, menu: [], primeiros_passos: null, suporte: null }
        : { modo: 'cliente', cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false }, responsavel: cenario.responsavel ?? true, ver_como: cenario.verComo ? { modo: 'editar' } : null, menu: cenario.menu ?? MENU, primeiros_passos: null, suporte: { whatsapp: '5511900000000', link: 'https://wa.me/5511900000000' }, numeros_limite: 3, ia_por_numero: iaPorNumero(cenario.estadoDaIa), ...(cenario.ativacao ? { ativacao: etapasDaAtivacao(cenario.ativacao) } : {}) });
    if (caminho === '/api/equipe/acesso-atual')
      return cenario.verComo ? json(rota, { acesso_id: 1, cliente_id: 1, cliente_nome: 'Clínica Exemplo', modo: 'editar', expira_em: new Date(Date.now() + 3_600_000).toISOString() }) : json(rota, { detail: 'sem acesso' }, 404);
    if (caminho === '/api/docs') return rota.fulfill({ status: 200, contentType: 'text/markdown; charset=utf-8', body: DOCUMENTACAO_DE_EXEMPLO });
    if (cenario.numeroDeComandos && caminho === '/api/atendimento/comandos') return json(rota, { numero_id: 1, gateway_ativo: false });
    if (cenario.numeroDeComandos && /^\/api\/atendimento\/numeros\/1\/config$/.test(caminho)) return json(rota, { ...(exemplo(caminho, url.searchParams) as object), papel: 'comandos', modo: 'desligado' });
    if (/^\/api\/cliente\/atendimento\/\d+$/.test(caminho) && (cenario.estadoDaIa || cenario.retomada)) {
      const base = exemplo(caminho, url.searchParams) as Record<string, unknown>;
      const retomada = cenario.retomada === 'sem' ? null : { estado: cenario.retomada ?? 'ligada', tentativas_dias: [1, 3, 7], enviadas_30_dias: 4, responderam_30_dias: 2 };
      const ate = new Date(Date.now() + 5 * 86_400_000 - 3 * 3_600_000).toISOString().slice(0, 19);
      const como = cenario.estadoDaIa === 'pausada' ? { como_responde: 'desligado' } : cenario.estadoDaIa === 'acompanhada' ? { como_responde: 'acompanhado', acompanhado_ate: ate } : {};
      return json(rota, { ...base, ...como, retomada });
    }
    if (caminho === '/api/cliente/uso') return json(rota, { mes: new Date().toISOString().slice(0, 7), respostas_da_ia: cenario.uso === 'alto' ? 900 : 320, franquia: 1000, situacao: cenario.uso === 'alto' ? 'alto' : 'normal' });
    if (caminho === '/api/numeros' && (cenario.ativacao === 'sem-whatsapp' || cenario.ativacao === 'andamento')) return json(rota, []);
    if (caminho === '/api/numeros' && !cenario.numeroDesconectado) return json(rota, (exemplo(caminho, url.searchParams) as { status: string; conexao: string; motivo: string | null }[]).map((n) => ({ ...n, status: 'conectado', conexao: 'conectado', motivo: null })));
    if (caminho === '/api/conta/cobranca') return cenario.cobranca ? json(rota, cobrancaDeExemplo(cenario.cobranca)) : json(rota, { detail: 'sem cobrança' }, 404);

    if (caminho === '/api/atendimento/conversas') return json(rota, CONVERSAS);
    if (/^\/api\/atendimento\/conversas\/\d+$/.test(caminho)) {
      const id = Number(caminho.split('/').pop());
      const base = CONVERSAS.find((c) => c.conversa_id === id) ?? CONVERSAS[0];
      return json(rota, {
        ...base,
        mensagens: recentes,
        mensagens_anteriores: anteriores > 0,
        eventos: [{ id: 1, tipo: 'estado', de: 'ia', para: 'humano', origem: 'painel', dados: {}, criado_em: AGORA() }],
        pedidos: [],
        motivo_transferencia: null,
      });
    }
    if (/^\/api\/atendimento\/conversas\/\d+\/mensagens$/.test(caminho)) {
      const antesDe = Number(url.searchParams.get('antes_de'));
      const antes = todas.filter((m) => m.id < antesDe);
      const pagina30 = antes.slice(-30);
      return json(rota, { mensagens: pagina30, proximo: antes.length > pagina30.length ? pagina30[0].id : null });
    }

    const dado = exemplo(caminho, url.searchParams);
    if (dado !== undefined) return json(rota, dado);
    semSimulacao.add(`${metodo} ${caminho}`);
    return json(rota, []);
  });

  return { semSimulacao };
}

// A sessão fica no localStorage (nada de login pela tela): o token vale uma hora e o servidor simulado aceita qualquer um
// acesso: a aba é um "Ver como" da equipe (o acesso fica só na sessionStorage da aba)
export async function entrarComoSessao(pagina: Page, tema?: string, acesso = false): Promise<void> {
  await pagina.addInitScript(
    ([expira, temaDaEquipe, comoAcesso]) => {
      localStorage.setItem('assistente.token', 'token-de-exemplo');
      localStorage.setItem('assistente.expira_em', expira);
      if (temaDaEquipe) localStorage.setItem('assistente.tema-da-equipe', temaDaEquipe);
      if (comoAcesso) sessionStorage.setItem('assistente.acesso', JSON.stringify({ token: 'token-de-acesso', cliente_id: 1, modo: 'editar', expira_em: expira, tema: 'deu-retorno' }));
    },
    [new Date(Date.now() + 3_600_000).toISOString(), tema ?? '', acesso] as const,
  );
}
