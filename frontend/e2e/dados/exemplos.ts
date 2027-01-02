// Dados de exemplo (inventados, nenhum dado real) das respostas que as telas dos dois painéis pedem. Cada função devolve o corpo ou undefined (sem simulação).
import { mensagensDeExemplo } from './mensagens';

const agora = () => new Date();
const iso = (minutosAtras = 0) => new Date(agora().getTime() - minutosAtras * 60_000).toISOString();
const dia = (diasAtras = 0) => iso(diasAtras * 1440).slice(0, 10);

const NUMEROS = [
  { id: 1, instancia: 'recepcao', apelido: 'Recepção', telefone: '5511999990001', status: 'conectado', status_em: iso(600), principal: true, ativo: true, destino_padrao: null, conversas: 3, motivo: null, proxima_tentativa: null, aviso: null, conexao: 'conectado' },
  { id: 2, instancia: 'financeiro', apelido: 'Financeiro', telefone: '5511999990002', status: 'desconectado', status_em: iso(90), principal: false, ativo: true, destino_padrao: null, conversas: 1, motivo: 'sessao_encerrada', proxima_tentativa: null, aviso: null, conexao: 'desconectado' },
];

const RESUMO = NUMEROS.map((n) => ({ numero_id: n.id, modo: 'ia_primeiro', papel: 'atendimento', horario: 'dentro', grupo_configurado: true, aguardando: n.id === 1 ? 2 : 0, sugestoes_sem_avaliacao: 1, ia_responde: n.id === 1, motivo: n.id === 1 ? 'ia_primeiro' : 'desconectado', frase: n.id === 1 ? 'A IA responde primeiro neste número.' : 'O número está desconectado.' }));

const CONFIG_DO_NUMERO = (id: number) => ({
  numero_id: id, modo: 'ia_primeiro', agente_id: null, limite_diario_usd: 5, agrupamento_s: 8, carencia_s: 300, retorno_ia_min: 30,
  horario_json: JSON.stringify({ seg: [['08:00', '12:00'], ['13:00', '18:00']], ter: [['08:00', '18:00']], qua: [['08:00', '18:00']], qui: [['08:00', '18:00']], sex: [['08:00', '18:00']], sab: [['08:00', '12:00']], feriados: ['2026-12-25'] }),
  fuso: 'America/Sao_Paulo', max_respostas_hora: 30, max_turnos_ia: 12, grupo_interno_jid: '120363000000000001@g.us', alerta_sem_resposta_min: 10,
  mensagem_transferencia: 'Vou chamar uma pessoa da equipe para continuar com você.', atualizado_em: iso(1000), endpoint_configurado: false,
  provedor: 'nuvem', provedor_configurado: true, ia_instrucoes: 'Seja cordial e objetivo. Ofereça sempre os horários livres.', ia_base: 'Serviços e preços\n- Limpeza de pele: R$ 180,00\n- Massagem: R$ 150,00', ia_modelo: null,
  papel: 'atendimento', comandos_autorizados: ['5511999990009'], gateway_ativo: false, ia_editavel_aqui: true,
});

const AGUARDANDO = [
  { conversa_id: 2, numero_id: 1, numero_apelido: 'Recepção', nome: 'Carlos Exemplo', telefone: '5511999990002', motivo: 'O cliente pediu para falar com uma pessoa.', desde: iso(35), alertas_enviados: 1, alerta_sem_resposta_min: 10, ultima_mensagem: 'Quero falar com alguém, por favor.' },
  { conversa_id: 4, numero_id: 1, numero_apelido: 'Recepção', nome: null, telefone: '5511999990004', motivo: 'Passou do limite de turnos da IA.', desde: iso(12), alertas_enviados: 0, alerta_sem_resposta_min: 10, ultima_mensagem: 'Ainda estou esperando a resposta.' },
];

const tempos = { mediana_s: 42, p90_s: 190, amostras: 18 };
const totais = () => ({
  volume: { conversas_atendidas: 48, contatos_novos: 12, mensagens_recebidas: 310 },
  ia: { ligada: true, conversas: 40, resolvidas: 31, taxa: 0.775 },
  tempos: { rodadas: 60, respondidas_ia: 41, respondidas_colaborador: 15, sem_resposta: 4, primeira_resposta: tempos, primeira_resposta_ia: tempos, primeira_resposta_colaborador: { mediana_s: 300, p90_s: 900, amostras: 15 }, espera_transferencia: { mediana_s: 420, p90_s: 1200, amostras: 9 } },
  transferencias: { total: 9, por_motivo: [{ motivo: 'empresa', rotulo: 'Pedido da equipe', total: 5 }, { motivo: 'muitos_turnos', rotulo: 'Muitos turnos', total: 4 }], sem_resposta: 2, com_realerta: 1 },
  fora_do_horario: { rodadas: 8, respondidas: 7 },
});

const INDICADORES = () => ({
  ...totais(),
  periodo: { desde: dia(6), ate: dia(0), dias: 7 },
  numero_id: null,
  numeros: NUMEROS.map((n) => ({ numero_id: n.id, apelido: n.apelido })),
  por_numero: NUMEROS.map((n) => ({ numero_id: n.id, apelido: n.apelido, conversas: 24, respondidas_ia: 20, transferencias_recebidas: 4, primeira_resposta_colaborador: tempos, espera_transferencia: tempos, sem_resposta: 1 })),
  por_dia: Array.from({ length: 7 }, (_, i) => ({ dia: dia(6 - i), conversas: 5 + i, respondidas_ia: 4 + i, respondidas_colaborador: 1 })),
  mapa_hora: Array.from({ length: 7 }, (_, d) => Array.from({ length: 24 }, (_, h) => (h >= 8 && h <= 18 ? (d + h) % 9 : 0))),
  saude: { numeros: { conectados: 1, ativos: 2, lista: NUMEROS.map((n) => ({ numero_id: n.id, apelido: n.apelido, status: n.status, status_em: n.status_em, modo: 'ia_primeiro', papel: 'atendimento' })) }, pedidos: 120, falhas: { total: 3, por_codigo: { timeout: 2, limite: 1 } }, duracao_ms: { mediana: 1800, p90: 4200, amostras: 120 }, descartadas: { total: 2, por_motivo: { duplicada: 2 } } },
  sombra: { avaliadas: 10, boa: 8, taxa_boa: 0.8 },
  anterior: { ...totais(), desde: dia(13), ate: dia(7) },
  sem_resposta_min: 15,
});

const SEM_RESPOSTA = { total: 2, sem_resposta_min: 15, conversas: [
  { conversa_id: 1, numero_id: 1, numero_apelido: 'Recepção', nome: 'Paula Exemplo', estado: 'ia', desde: iso(40), ultima_em: iso(40), ultima_mensagem: 'Alguém me responde?' },
  { conversa_id: 3, numero_id: 1, numero_apelido: 'Recepção', nome: null, estado: 'humano', desde: iso(70), ultima_em: iso(70), ultima_mensagem: '[imagem]' },
] };

const LOTE = (id: number) => ({ id, numero_id: 1, numero_apelido: 'Recepção', nome: `Aviso de retorno ${id}`, estado: id === 1 ? 'em_andamento' : 'concluido', pausa_motivo: null, proximo_envio_em: iso(-3), intervalo_min_s: 30, intervalo_max_s: 90, janela_inicio: '08:00', janela_fim: '18:00', falhas_seguidas: 0, login: 'paula', criado_em: iso(300 * id), encerrado_em: id === 1 ? null : iso(100), total: 40, contagens: { enviado: 25, pendente: 12, falhou: 3 } });

const CLIENTE_SUPORTE = (id: number, nome: string) => ({
  id, nome, situacao: 'ativo', assinatura: 'ativa', numeros_total: 2, numeros_conectados: 1, numero_pior_status: 'desconectado', numero_pior_status_em: iso(90), ultima_recebida_em: iso(5), falhas_24h: 2, esperando_agora: 1, sem_resposta_agora: 1,
  custo_ia_mes_usd: 12.5, limite_custo_ia_usd: 20, custo_ia_percentual: 62, inicio_do_teste: null, dia_do_teste: null, minutos_de_suporte_mes: 25, calculado_em: iso(2), atualizado_ha_s: 120, erro_em: null, atencao: ['numero_desconectado'], dados_completos: false, dados_faltando: ['cep', 'documento'],
});

const CADASTRO = (id: number) => ({ id, nome: `Clínica Exemplo ${id}`, situacao: 'pendente', origem: 'cadastro', nicho: 'estetica', criado_em: iso(2000), responsavel: { nome: 'Paula Exemplo', email: 'paula@exemplo.invalid' }, formulario: { estado: 'enviado', enviado_em: iso(1500), resumo: { nome_da_clinica: 'Clínica Exemplo', cidade: 'São Paulo', conversas_por_dia: '10_a_30' } }, aceites_em_dia: true, abaixo_do_criterio: false, base_da_ia_preenchida: true });

const DADOS_CADASTRAIS = { tipo_pessoa: 'juridica', nome_do_negocio: 'Clínica Exemplo', nome_legal: 'Clínica Exemplo Ltda', documento: null, responsavel_nome: 'Paula Exemplo', responsavel_papel: 'Sócia', responsavel_telefone: '11999990001', responsavel_email: 'paula@exemplo.invalid', responsavel_cpf: null, cep: null, logradouro: null, numero: null, complemento: null, bairro: null, cidade: 'São Paulo', uf: 'SP', codigo_ibge: null, email_fiscal: null };

// Spec X, lote 2: as seis etapas da ativação na ficha da equipe (a equipe conferiu os serviços e marcou a conversa)
const ATIVACAO_DA_FICHA = [
  { etapa: 'cadastro_aprovado', estado: 'feito' },
  { etapa: 'servicos_conferidos', estado: 'feito' },
  { etapa: 'conversa_de_ativacao', estado: 'andamento', marcada_para: new Date(Date.now() + 2 * 86_400_000).toISOString() },
  { etapa: 'whatsapp_conectado', estado: 'falta' },
  { etapa: 'primeira_semana_acompanhada', estado: 'falta' },
  { etapa: 'ia_respondendo', estado: 'falta' },
];

const LINHAS_DE_LOG = Array.from({ length: 30 }, (_, i) => ({ id: 300 - i, criado_em: iso(i * 3).replace('T', ' ').slice(0, 23), nivel: i % 7 === 0 ? 'ERROR' : i % 3 === 0 ? 'WARNING' : 'INFO', origem: i % 2 ? 'webhook' : 'atendimento', mensagem: `Evento de exemplo número ${i} processado para a conversa ${1 + (i % 3)}.`, traceback: i % 7 === 0 ? 'Traceback (exemplo)\n  linha 1\n  linha 2' : null }));

const FICHA_DE_COBRANCA = {
  assinatura: { id: 1, estado: 'ativa', estado_calculado: 'ativa', plano: 'completo', plano_nome: 'Completo', periodicidade: 'mensal', teste_ate: null, suspensa_por: null, cancelar_em: null, dias_de_atraso: 0, cortesia: false, ligada_no_asaas: true, forma: 'cartao', cartao_confirmado: true, valor_hoje_centavos: 39900, proximo_vencimento: dia(-10), valor_proximo_vencimento_centavos: 39900 },
  condicoes: [{ id: 1, tipo: 'desconto', valor: 10, inicio: dia(60), fim: null, motivo: 'Cliente antigo', criado_por: 'Marina', encerrada_em: null, motivo_do_encerramento: null }],
  pagamentos: Array.from({ length: 10 }, (_, i) => ({ id: i + 1, vencimento: dia(30 * i), valor_centavos: 39900, forma: 'cartao', estado: i === 0 ? 'pendente' : 'pago', pago_em: i === 0 ? null : dia(30 * i), link_fatura: null, baixa_manual_motivo: null })),
  eventos: Array.from({ length: 6 }, (_, i) => ({ id: i + 1, acao: 'criar', de: 'nenhuma', para: 'ativa', origem: 'equipe', motivo: 'Teste concluído', em: iso(2000 * (i + 1)), membro: 'Marina' })),
  cortesias_no_mes: 0,
};
const PLANOS = [
  { codigo: 'essencial', nome: 'Essencial', ativo: true, precos: [{ id: 1, periodicidade: 'mensal', valor_centavos: 19900, vigente_desde: dia(300), aplicacao: 'novos', dias_para_existentes: null, existentes_a_partir_de: null, motivo: 'Preço inicial', criado_por: 'Marina' }], vigentes: { mensal: 19900, anual: 199000 }, preco_numero_adicional_centavos: 4900 },
  { codigo: 'completo', nome: 'Completo', ativo: true, precos: [{ id: 2, periodicidade: 'mensal', valor_centavos: 39900, vigente_desde: dia(300), aplicacao: 'novos', dias_para_existentes: null, existentes_a_partir_de: null, motivo: 'Preço inicial', criado_por: 'Marina' }], vigentes: { mensal: 39900, anual: null }, preco_numero_adicional_centavos: null },
];
const TERMOS = [{ documento: 'termos', titulo: 'Termos de uso', versao: '3', sha256: 'abc123', exige_novo_aceite: false }, { documento: 'privacidade', titulo: 'Política de privacidade', versao: '2', sha256: 'def456', exige_novo_aceite: false }];


const HORARIO = { seg: [['08:00', '12:00'], ['13:00', '18:00']], ter: [['08:00', '18:00']], qua: [['08:00', '18:00']], qui: [['08:00', '18:00']], sex: [['08:00', '18:00']], sab: [['08:00', '12:00']], feriados: ['2026-12-25'] };
const RECURSOS = [
  { id: 1, tipo: 'profissional', nome: 'Marina', ordem: 1, expediente: HORARIO, ativo: true },
  { id: 2, tipo: 'profissional', nome: 'Rafael', ordem: 2, expediente: HORARIO, ativo: true },
  { id: 3, tipo: 'sala', nome: 'Sala 1', ordem: 3, expediente: null, ativo: true },
];
const SERVICOS_DA_AGENDA = [
  { id: 1, nome: 'Limpeza de pele', duracao_min: 60, recurso_ids: [1, 3] },
  { id: 2, nome: 'Massagem relaxante', duracao_min: 50, recurso_ids: [2, 3] },
  { id: 3, nome: 'Consulta de avaliação', duracao_min: 30, recurso_ids: [1, 2] },
];
const dataDeHoje = () => dia(0);
const COMPROMISSOS = Array.from({ length: 14 }, (_, i) => {
  const d = dia(-(i % 5));
  const hora = 8 + (i % 9);
  const hh = String(hora).padStart(2, '0');
  const fim = String(hora + 1).padStart(2, '0');
  return {
    id: i + 1, inicio: `${d}T${hh}:00:00-03:00`, fim: `${d}T${fim}:00:00-03:00`, data_local: d, hora_local: `${hh}:00`, hora_fim_local: `${fim}:00`,
    situacao: i % 4 === 0 ? 'pendente' : i % 4 === 1 ? 'confirmado' : 'marcado', origem: i % 3 === 0 ? 'ia' : 'painel', encaixe: false,
    servico: { id: 1 + (i % 3), nome: SERVICOS_DA_AGENDA[i % 3].nome }, titulo: null,
    contato: { nome: `Contato Exemplo ${i + 1}`, telefone: `55119999${String(2000 + i)}`, conversa_id: 1 + (i % 3), faltas_12_meses: i % 5 === 0 ? 2 : 0 },
    recursos: [{ id: 1 + (i % 2), tipo: 'profissional', nome: i % 2 ? 'Rafael' : 'Marina' }], observacao: i % 3 === 0 ? 'Prefere o período da manhã.' : null,
    pendente_ate: i % 4 === 0 ? iso(-120) : null, acoes: ['confirmar', 'mover', 'cancelar'],
  };
});
const CONFIG_DA_AGENDA = { nome: 'Agenda da clínica', fuso: 'America/Sao_Paulo', expediente: HORARIO, ativa: true, ligada_em: iso(20000), modo_ia: 'marca', antecedencia_min: 120, horizonte_dias: 30, passo_min: 15, ofertas: 3, max_futuros_por_contato: 2, ia_altera_ate_horas: 24, distribuicao: 'equilibrio', sugerir_apos_faltas: 2, pendente_validade_min: 60, confirmacao_ativa: true, confirmacao_hora: '18:00', lembrete_min_antes: 120, lista_de_espera: true, texto_confirmacao: null, texto_lembrete: null, aviso_sem_confirmacao_hora: '08:00' };
const INDICADORES_DO_CLIENTE = () => ({
  periodo: { desde: dia(6), ate: dia(0), dias: 7 }, numero_id: null, numeros: NUMEROS.map((n) => ({ numero_id: n.id, apelido: n.apelido })), conversas_atendidas: 48,
  mapa_hora: Array.from({ length: 7 }, (_, d) => Array.from({ length: 24 }, (_, h) => (h >= 8 && h <= 18 ? (d + h) % 9 : 0))),
  por_dia: Array.from({ length: 7 }, (_, i) => ({ dia: dia(6 - i), conversas: 5 + i, respondidas_ia: 4 + i, respondidas_equipe: 1 })),
  resolvidas_pela_ia: { ligada: true, conversas: 40, resolvidas: 31, taxa: 0.775 },
  transferencias: { total: 9, conversas: 6, por_motivo: [{ motivo: 'empresa', texto: 'Pedido da equipe', total: 5 }, { motivo: 'muitos_turnos', texto: 'Conversa longa', total: 4 }] },
  espera_apos_transferencia: { mediana_s: 420, amostras: 9 },
  retomadas: { enviadas: 12, responderam: 5 },
  avaliacoes: { marcados: 4, pre_agendados: 3 },
});
const ACESSOS = { funcoes: [
  { funcao: 'agenda', rotulo: 'Agenda', descricao: 'Calendário e marcação pela IA.', tipo: 'liga', ligada: true, limite: null, padrao: 0, maximo: null, motivo: 'Combinado no contrato', por: 'Marina', em: iso(900) },
  { funcao: 'numeros_extras', rotulo: 'Números de WhatsApp', descricao: 'Quantos números a conta pode ter.', tipo: 'limite', ligada: true, limite: 3, padrao: 1, maximo: 10, motivo: null, por: null, em: null },
], historico: [{ funcao: 'agenda', rotulo: 'Agenda', ligada: true, limite: null, motivo: 'Combinado no contrato', por: 'Marina', em: iso(900) }] };
const REGRAS_FIXAS = { publicada: { versao: 3, publicado_em: iso(5000), publicado_por: 'Marina', motivo: 'Ajuste do tom', texto: 'Nunca invente preço.\nSempre confirme o nome do cliente.\nPasse para a equipe quando houver reclamação.' }, rascunho: null, pode_publicar: true, texto_max: 8000 };
const DOCS = ['# Guia do painel', ...Array.from({ length: 12 }, (_, i) => `\n## Seção ${i + 1}\n\n${'Este é um parágrafo de exemplo da documentação, com texto suficiente para ocupar algumas linhas na tela. '.repeat(6)}\n\n- Primeiro ponto da seção ${i + 1}\n- Segundo ponto da seção ${i + 1}\n\n| Campo | Descrição |\n|---|---|\n| nome | O nome do item ${i + 1} |\n| estado | O estado do item ${i + 1} |\n`)].join('\n');

export const DOCUMENTACAO_DE_EXEMPLO = DOCS;

export function exemplo(caminho: string, consulta: URLSearchParams): unknown {
  switch (caminho) {
    case '/api/numeros': return NUMEROS;
    case '/api/atendimento/numeros/resumo': return RESUMO;
    case '/api/atendimento/comandos': return { numero_id: null, gateway_ativo: false };
    case '/api/atendimento/modos': return NUMEROS.map((n) => ({ numero_id: n.id, modo: 'ia_primeiro', papel: 'atendimento' }));
    case '/api/atendimento/aguardando': return AGUARDANDO;
    case '/api/atendimento/indicadores': return INDICADORES();
    case '/api/atendimento/indicadores/sem-resposta': return SEM_RESPOSTA;
    case '/api/atendimento/envios': return [LOTE(1), LOTE(2)];
    case '/api/atendimento/sugestoes': return [];
    case '/api/atendimento/sugestoes/resumo': return { total: 12, sem_avaliacao: 3, avaliadas: 9, boas: 7 };
    case '/api/conta/config': return { cadastro_aberto: true, google: false, email: true };
    case '/api/cliente/uso': return { mes: new Date().toISOString().slice(0, 7), respostas_da_ia: 320, franquia: 1000, situacao: 'normal' };
    case '/api/cliente/inicio': return { periodo: { desde: dia(6), ate: dia(0) }, atendidas: 48, fora_do_horario: 8, primeira_resposta_mediana_s: 42, esperando_agora: 2, sem_resposta_agora: 1, passadas_para_a_equipe: 9, passadas_em_conversas: 6, ia_pausada_no_periodo: false, anterior: { existe: true, atendidas: 40, fora_do_horario: 6, primeira_resposta_mediana_s: 55 }, retomadas: null, proximos_passos: null };
    case '/api/conta/termos': return TERMOS;
    case '/api/conta/aceites': return TERMOS.map((t) => ({ documento: t.documento, versao: t.versao, aceito_em: iso(5000), origem: 'cadastro' }));
    case '/api/conta/dados-cadastrais': return { versao: 1, atualizado_em: iso(3000), dados: DADOS_CADASTRAIS, completo: false, faltando: ['cep', 'documento'], pode_trocar_documento: true, somente_leitura: false };
    case '/api/equipe/atualizacoes': return { atualizacoes: [{ data: dia(1), titulo: 'Conversas mais fáceis de ler', para: ['clientes', 'equipe'], linhas: ['A lista de mensagens agora rola sozinha.'], o_que_fazer: null, pr: null, numero: 12 }] };
    case '/api/equipe/cadastros': return { aprovados_na_semana: 2, cadastros: [CADASTRO(1), CADASTRO(2), CADASTRO(3)] };
    case '/api/equipe/cadastros/aprovados': return { aprovados_na_semana: 2, cadastros: [{ ...CADASTRO(9), situacao: 'ativo', aprovado_em: iso(1000), aprovado_por: 'Marina' }] };
    case '/api/equipe/leads': return { leads: [{ id: 1, nome: 'Ana Exemplo', whatsapp: '5542900000001', nicho: 'estetica', volume: 'ate_20', pagina: '/estetica/', campanha: { fonte: 'meta' }, status: 'novo', motivo_perda: null, nota: 'Quer ver a agenda', envios: 1, politica_versao: '5', criado_em: iso(60), atualizado_em: iso(60), primeiro_contato_em: null, link_conversa: 'https://wa.me/5542999332773?text=Oi' }], total: 1, pagina: 1, por_pagina: 50, novos: 1 };
    case '/api/equipe/esperando': return { total: 2, clientes: [{ cliente_id: 1, nome: 'Clínica Exemplo', esperando: 2 }] };
    case '/api/equipe/suporte/clientes': return [CLIENTE_SUPORTE(1, 'Clínica Exemplo'), CLIENTE_SUPORTE(2, 'Estética Modelo'), CLIENTE_SUPORTE(3, 'Espaço Demonstração')];
    case '/api/equipe/suporte/bases-em-bloco-unico': return { total: 1, contas: [{ cliente_id: 2, nome: 'Estética Modelo', numeros: 1 }], clientes_com_falha: 0 };
    case '/api/equipe/clientes': return [{ id: 1, nome: 'Clínica Exemplo', situacao: 'ativo' }, { id: 2, nome: 'Estética Modelo', situacao: 'ativo' }];
    case '/api/equipe/membros': case '/api/equipe/membros/todos': return [{ id: 1, nome: 'Marina', login: 'marina', ativo: true, tipo: 'membro', publicar_ia: true, criado_em: iso(9000) }, { id: 2, nome: 'Rafael', login: 'rafael', ativo: true, tipo: 'membro', publicar_ia: false, criado_em: iso(8000) }];
    case '/api/usuarios': return [{ id: 1, login: 'paula', nome: 'Paula Exemplo', ativo: true, trocar_senha: false, criado_em: iso(9000), atualizado_em: iso(5000), ultimo_login_em: iso(60), permissoes: { atendimento_conversas: 'editar', atendimento_indicadores: 'ver' } }, { id: 2, login: 'rafael', nome: 'Rafael Exemplo', ativo: false, trocar_senha: true, criado_em: iso(8000), atualizado_em: iso(5000), ultimo_login_em: null, permissoes: {} }];
    case '/api/cliente/usuarios': return [{ id: 1, login: 'paula', nome: 'Paula Exemplo', ativo: true, trocar_senha: false, criado_em: iso(9000), atualizado_em: iso(5000), ultimo_login_em: iso(60), permissoes: { atendimento_conversas: 'editar' }, responsavel: true }, { id: 2, login: 'rafael', nome: 'Rafael Exemplo', ativo: true, trocar_senha: false, criado_em: iso(8000), atualizado_em: iso(5000), ultimo_login_em: iso(600), permissoes: {}, responsavel: false }];
    case '/api/auditoria': return { itens: Array.from({ length: 25 }, (_, i) => ({ id: 100 - i, usuario_id: 1, login: 'paula', metodo: i % 2 ? 'PUT' : 'POST', rota: '/api/numeros/{id}', alvo: { id: 1 }, status: 200, criado_em: iso(i * 11) })), proximo: null };
    case '/api/logs': return { itens: LINHAS_DE_LOG, proximo: null };
    case '/api/logs/origens': return { itens: ['webhook', 'atendimento', 'evolution'] };
    case '/api/agentes': return [{ id: 1, nome: 'Assistente do dono', system_prompt: 'Você ajuda o dono com recados e tarefas.', modelo: 'modelo-exemplo', ferramentas: ['agenda', 'lembretes'], ativo: true, criado_em: iso(9000), atualizado_em: iso(4000) }, { id: 2, nome: 'Secretária', system_prompt: 'Você organiza a agenda.', modelo: 'modelo-exemplo', ferramentas: [], ativo: false, criado_em: iso(8000), atualizado_em: iso(3000) }];
    case '/api/agentes/1': return { id: 1, nome: 'Assistente do dono', system_prompt: 'Você ajuda o dono com recados e tarefas.', modelo: 'modelo-exemplo', ferramentas: ['agenda'], ativo: true, criado_em: iso(9000), atualizado_em: iso(4000) };
    case '/api/opcoes': return { modelos: [{ id: 'modelo-exemplo', nome: 'Modelo de exemplo' }], ferramentas: ['agenda', 'lembretes'], tipos_destino: ['agente', 'servico'] };
    case '/api/servicos': return [{ id: 1, nome: 'Planilha de pedidos', webhook_url: 'https://exemplo.invalid/hook', headers: {}, ativo: true, permite_rede_interna: false, criado_em: iso(7000) }];
    case '/api/servicos/1': return { id: 1, nome: 'Planilha de pedidos', webhook_url: 'https://exemplo.invalid/hook', headers: { 'X-Exemplo': '***' }, ativo: true, permite_rede_interna: false, criado_em: iso(7000) };
    case '/api/conversas': return [1, 2, 3].map((id) => ({ id, numero_id: 1, numero_apelido: 'Recepção', jid: `55119999000${id}@s.whatsapp.net`, apelido: id === 1 ? 'Paula Exemplo' : null, tipo_jid: 'contato', destino_tipo: 'agente', destino_id: 1, destino_nome: 'Assistente do dono', autorizada: id !== 3, responder_sempre: false, criada_em: iso(9000), ultima_mensagem_em: iso(id * 30), limite_diario_usd: null }));
    case '/api/custos': return { hoje: 0.42, ultimos_7_dias: 3.1, mes_atual: 11.8, periodo: { de: dia(29), ate: dia(0), total: 11.8 }, por_dia: Array.from({ length: 14 }, (_, i) => ({ dia: dia(13 - i), total: 0.3 + (i % 5) / 10 })), por_conversa: [], por_agente: [], por_modelo: [] };
    case '/api/conta': return { prefixo_conexao: 'atend-exemplo' };
    case '/api/cliente/agenda': return { agenda: { fuso: 'America/Sao_Paulo', ativa: true, modo_ia: 'marca', passo_min: 15, expediente: HORARIO }, recursos: RECURSOS, servicos: SERVICOS_DA_AGENDA, pode_configurar: true, pode_avisar_contato: true, pode_abrir_conversa: true, hoje: dataDeHoje() };
    case '/api/cliente/agenda/hoje': return { data: dataDeHoje(), ativa: true, modo_ia: 'marca', total: 9, confirmados: 5, sem_confirmacao: 4, pendentes: { total: 3, itens: COMPROMISSOS.slice(0, 3).map((c) => ({ id: c.id, inicio: c.inicio, hora_local: c.hora_local, data_local: c.data_local, contato_nome: c.contato.nome, servico_nome: c.servico.nome })) }, marcados_pela_ia_7_dias: 12 };
    case '/api/cliente/agenda/compromissos': return COMPROMISSOS;
    case '/api/cliente/agenda/bloqueios': return [{ id: 1, recurso_id: 1, inicio: `${dia(0)}T12:00:00-03:00`, fim: `${dia(0)}T13:00:00-03:00`, motivo: 'Almoço', origem: 'painel' }];
    case '/api/cliente/agenda/horarios': return [{ inicio: `${dia(-1)}T09:00:00-03:00`, fim: `${dia(-1)}T10:00:00-03:00`, data_local: dia(-1), hora_local: '09:00', recursos: [{ id: 1, tipo: 'profissional', nome: 'Marina' }], texto: 'Amanhã às 09:00 com a Marina' }];
    case '/api/cliente/agenda/faltas': return { de: dia(29), ate: dia(0), total: 40, atendidos: 34, faltas: 4, sem_registro: 2, taxa: 10.5, por_servico: SERVICOS_DA_AGENDA.map((x, i) => ({ servico_id: x.id, nome: x.nome, total: 14 - i, atendidos: 12 - i, faltas: 1 + i, sem_registro: 1, taxa: 7.7 + i })) };
    case '/api/cliente/agenda/espera': return { ligada: true, recuperados: 3, dias_do_indicador: 30, entradas: Array.from({ length: 8 }, (_, i) => ({ id: i + 1, conversa_id: 1 + (i % 3), contato: `Contato Exemplo ${i + 1}`, servico_id: 1, servico: 'Limpeza de pele', recurso_id: null, recurso: null, preferencia: 'às quintas, à tarde', dias: ['qui'], periodos: ['tarde'], situacao: i % 3 === 0 ? 'ofertada' : 'ativa', ofertado_inicio: i % 3 === 0 ? `${dia(-1)}T15:00:00-03:00` : null, ofertado_ate: i % 3 === 0 ? `${dia(-1)}T18:00:00-03:00` : null, valido_ate: dia(-20), origem: 'painel', criado_em: iso(3000) })) };
    case '/api/cliente/agenda/configuracao': return { agenda: CONFIG_DA_AGENDA, recursos: RECURSOS.map((r) => ({ ...r, compromissos_futuros: 2 })), servicos: SERVICOS_DA_AGENDA.map((x) => ({ ...x, pausa_inicio_min: null, pausa_min: null, intervalo_depois_min: 0, ia_pode_marcar: true, nota_para_ia: null, ativo: true, compromissos_futuros: 3 })), fusos: [] };
    case '/api/cliente/agenda/situacao': return { ativa: true, ligada_em: iso(20000) };
    case '/api/cliente/agenda/uso-da-ia': return { periodo: { desde: dia(29), ate: dia(0), dias: 30 }, respostas: 120, custo_usd: 1.2 };
    case '/api/cliente/indicadores': return INDICADORES_DO_CLIENTE();
    case '/api/cliente/indicadores/agenda': return { periodo: { desde: dia(6), ate: dia(0), dias: 7 }, marcados: { ia: 8, painel: 4, grupo: 1, total: 13 }, fora_do_horario: { total: 3, percentual: 23, feriado: 0, fim_de_semana: 1, noite: 2 }, remarcados: { ia: 1, painel: 1, grupo: 0, total: 2 }, cancelados: { ia: 0, painel: 2, grupo: 0, total: 2 }, expirados: 1, confirmacao: { pedidas: 10, confirmadas: 7, taxa: 70 }, faltas: { atendidos: 20, faltas: 2, taxa: 9, sem_registro: 1 }, recuperados_pela_espera: 2, ocupacao: [{ recurso_id: 1, nome: 'Marina', minutos_de_expediente: 2400, minutos_ocupados: 1800, percentual: 75 }, { recurso_id: 2, nome: 'Rafael', minutos_de_expediente: 2400, minutos_ocupados: 900, percentual: 37 }] };
    case '/api/cliente/indicadores/por-atendente': return { periodo: { desde: dia(6), ate: dia(0), dias: 7 }, numero_id: null, atendentes: [{ nome: 'Marina', conversas: 14, respostas: 60, tempo_de_resposta_mediana_s: 240 }, { nome: 'Rafael', conversas: 9, respostas: 31, tempo_de_resposta_mediana_s: 420 }] };
    case '/api/equipe/cobranca/previa': return [{ cliente_id: 1, assinatura_id: 1, de: 'ativa', para: 'suspensa', dias_de_atraso: 12 }, { cliente_id: 2, assinatura_id: 2, de: 'ativa', para: 'inadimplente', dias_de_atraso: 5 }];
    case '/api/equipe/ia/regras-fixas': return REGRAS_FIXAS;
    case '/api/equipe/ia/regras-fixas/versoes': return [3, 2, 1].map((v) => ({ versao: v, publicado_em: iso(v * 2000), publicado_por: 'Marina', motivo: `Ajuste ${v}`, tamanho: 120 * v }));
    case '/api/equipe/ia/segmentos': return [{ segmento: 'estetica', nome: 'Estética', versao: 2, com_rascunho: false, clientes: 3, numeros: 4 }];
    case '/api/equipe/ia/ajustes-padrao': return {};
    case '/api/equipe/planos': return PLANOS;
    default:
      if (/^\/api\/atendimento\/numeros\/\d+\/config$/.test(caminho)) return CONFIG_DO_NUMERO(Number(caminho.split('/')[4]));
      if (/^\/api\/atendimento\/numeros\/\d+\/(ignorados|bloqueios)$/.test(caminho)) return [{ numero_id: 1, contato: '5511999990010', apelido: 'Fornecedor Exemplo', jid: '5511999990010@s.whatsapp.net', motivo: 'Não é cliente', criado_em: iso(900) }];
      if (/^\/api\/atendimento\/numeros\/\d+\/grupos$/.test(caminho)) return [{ jid: '120363000000000001@g.us', nome: 'Equipe Interna' }];
      if (/^\/api\/atendimento\/numeros\/\d+\/custos$/.test(caminho)) return { provedor: 'nuvem', hoje: 0.2, ultimos_30_dias: 4.4, desde: dia(29) };
      if (/^\/api\/atendimento\/envios\/\d+$/.test(caminho)) return { ...LOTE(Number(caminho.split('/').pop())), texto: 'Olá! Faz um tempo que você não nos visita. Quer agendar seu retorno?', itens: Array.from({ length: 12 }, (_, i) => ({ ordem: i + 1, telefone: `55119999${String(1000 + i)}`, estado: i < 8 ? 'enviado' : 'pendente', motivo: null, tentativas: 1, conversa_id: null, enviado_em: i < 8 ? iso(30 - i) : null })), proxima_pagina: null };
      if (/^\/api\/equipe\/suporte\/clientes\/\d+$/.test(caminho)) return { cliente: { id: 1, nome: 'Clínica Exemplo', situacao: 'ativo', criado_em: iso(20000) }, cadastro: { clinica: 'Clínica Exemplo', responsavel: { nome: 'Paula Exemplo', email: 'paula@exemplo.invalid', whatsapp: '5511999990001', telefone: '5511999990001', telefone_origem: 'dados_cadastrais' }, formulario_estado: 'enviado', aprovado_por: 'Marina' }, proximo_passo: null, ativacao: ATIVACAO_DA_FICHA, bases_em_bloco_unico: [], conta: { razao_social: 'Clínica Exemplo Ltda', documento: null, email_cobranca: 'paula@exemplo.invalid', nicho: 'estetica', origem: 'cadastro', aprovado_em: iso(19000), criado_em: iso(20000) }, assinatura: null, resumo: { ...CLIENTE_SUPORTE(1, 'x'), id: undefined, nome: undefined, situacao: undefined }, avisos: { numero_desconectado: { total: 1, ultimo_em: iso(90) } }, acessos: [{ membro: 'Marina', modo: 'ver', motivo: 'Suporte', aberto_em: iso(300), encerrado_em: iso(280), fim: iso(280), aberturas: 2, situacao: 'encerrado' }], suporte: { minutos_mes: 25, ultimos: [{ id: 1, em: iso(1000), canal: 'whatsapp', minutos: 15, resumo: 'Ajuste do horário de atendimento.', membro: 'Marina' }] } };
      if (/^\/api\/equipe\/clientes\/\d+\/acessos$/.test(caminho)) return ACESSOS;
      if (/^\/api\/equipe\/clientes\/\d+\/cobranca$/.test(caminho)) return FICHA_DE_COBRANCA;
      if (/^\/api\/equipe\/cadastros\/\d+$/.test(caminho)) return { ...CADASTRO(1), aprovado_em: null, aprovado_por: null, proximo_passo: null, ativacao: null, recusado_em: null, motivo_da_recusa: null, respostas: { nome_da_clinica: 'Clínica Exemplo', cidade: 'São Paulo', nicho: 'estetica', servicos_e_precos: 'Limpeza de pele R$ 180', como_conheceu: 'Indicação' }, aceites: [{ documento: 'termos', versao: '3', aceito_em: iso(1500), origem: 'cadastro' }], aprovados_na_semana: 2, whatsapp_em_outros_cadastros: [] };
      if (/^\/api\/equipe\/clientes\/\d+\/dados-cadastrais$/.test(caminho)) return { versao: 1, atualizado_em: iso(3000), dados: DADOS_CADASTRAIS, completo: false, faltando: ['cep', 'documento'], pode_trocar_documento: true, somente_leitura: false, historico: [], asaas: { ligado: false, pendente: false } };
      if (/^\/api\/cliente\/relatorios$/.test(caminho)) return [{ id: 1, tipo: 'mensal', titulo: 'Relatório de novembro', desde: dia(40), ate: dia(10), emitido_em: iso(14000) }, { id: 2, tipo: 'teste_d10', titulo: 'Dez dias de teste', desde: dia(60), ate: dia(50), emitido_em: iso(80000) }];
      if (/^\/api\/cliente\/relatorios\/(\d+|previa)$/.test(caminho)) return { id: 1, tipo: 'mensal', titulo: 'Relatório de novembro', desde: dia(40), ate: dia(10), emitido_em: iso(14000), versao_do_calculo: 1, identidade: { nome_exibicao: 'Clínica Exemplo', tem_logo: false }, conteudo: { desde: dia(40), ate: dia(10), dias: 30, abertura: null, numeros: { atendidas: 180, fora_do_horario: 30, fora_do_horario_respondidas: 28, primeira_resposta_mediana_s: 40, passadas_para_a_equipe: 25, contatos_novos: 60 }, retomadas: null, proximos_passos: null, conta_em_reais_motivo: 'sem_valor_medio', mapa_hora: Array.from({ length: 7 }, (_, d) => Array.from({ length: 24 }, (_, h) => (h >= 8 && h <= 18 ? (d + h) % 9 : 0))), agenda: { marcados: { ia: 20, painel: 8, grupo: 2, total: 30 }, fora_do_horario: { total: 6, percentual: 20, feriado: 0, fim_de_semana: 2, noite: 4 }, faltas: { atendidos: 24, faltas: 3, taxa: 11, sem_registro: 1 }, recuperados_pela_espera: 2 } } };
      if (/^\/api\/atendimento\/numeros\/\d+\/agente$/.test(caminho)) return { numero_id: 1, segmento: 'estetica', nome_do_modelo: 'Estética', versao_do_cliente: 1, versao_publicada: 2, atualizacao: { de: 1, para: 2, diferencas: [{ campo: 'ia_instrucoes', situacao: 'atualiza', antes: 'Texto antigo', depois: 'Texto novo' }, { campo: 'ia_base', situacao: 'mantem', antes: 'Base do cliente', depois: 'Base do modelo' }] }, ajustes: { proprios: {}, padrao: { turnos: 12 } }, historico: [{ quando: iso(9000), quem: 'Marina', acao: 'Aplicou o modelo' }] };
      if (/^\/api\/atendimento\/numeros\/\d+\/contexto$/.test(caminho)) return { regras_fixas_versao: 3, segmento: 'estetica', segmento_versao: 2, system: [{ type: 'text', text: 'Regras fixas de exemplo.' }, { type: 'text', text: 'Instruções do cliente de exemplo.' }] };
      if (/^\/api\/atendimento\/numeros\/\d+\/memoria$/.test(caminho)) return { numero_id: 1, chave_ativa: true, lembrar: true };
      if (/^\/api\/cliente\/atendimento\/\d+$/.test(caminho)) return { como_responde: 'ia_primeiro', instrucoes: 'Seja cordial e objetivo.', informacoes: 'Serviços e preços\n- Limpeza de pele: R$ 180,00', exemplos_das_secoes: {}, horario: HORARIO, fuso: 'America/Sao_Paulo', mensagem_ao_passar: 'Vou chamar uma pessoa da equipe.', avisar_sem_resposta_min: 10, retomada: { estado: 'ligada', tentativas_dias: [1, 3, 7], enviadas_30_dias: 4, responderam_30_dias: 2 } };
      if (/^\/api\/agentes\/\d+\/conversas$/.test(caminho)) return [1, 2].map((id) => ({ id, numero_id: 1, numero_apelido: 'Recepção', jid: `55119999000${id}@s.whatsapp.net`, apelido: `Contato ${id}`, tipo_jid: 'contato', destino_tipo: 'agente', destino_id: 1, destino_nome: 'Assistente do dono', autorizada: true, responder_sempre: false, criada_em: iso(9000), ultima_mensagem_em: iso(30) }));
      if (/^\/api\/conversas\/\d+\/mensagens$/.test(caminho)) return { mensagens: mensagensDeExemplo(40, 5000).map((m) => ({ id: m.id, jid: '5511999990001@s.whatsapp.net', papel: m.papel, autor_jid: null, autor_nome: m.autor_nome, conteudo: m.texto, criado_em: m.criado_em, tipo: m.tipo, autor: m.autor_nome, texto: m.texto })), proximo: null };
      if (/^\/api\/conversas\/\d+\/fatos$/.test(caminho)) return Array.from({ length: 6 }, (_, i) => ({ id: i + 1, jid: '5511999990001@s.whatsapp.net', texto: `Fato de exemplo número ${i + 1}: a pessoa prefere atendimento pela manhã.`, origem: i % 2 ? 'manual' : 'auto', criado_em: iso(i * 500) }));
      if (/^\/api\/conversas\/\d+\/perfil$/.test(caminho)) return { conteudo_md: '# Perfil\n\n- Prefere manhãs\n- Alérgica a um produto\n\n' + 'Anotação de exemplo. '.repeat(40), atualizado_em: iso(300) };
      if (/^\/api\/conversas\/\d+\/resumo$/.test(caminho)) return { resumo: 'Resumo de exemplo da conversa. '.repeat(30), atualizado_em: iso(300) };
      if (/^\/api\/conversas\/\d+$/.test(caminho)) return { id: 1, numero_id: 1, numero_apelido: 'Recepção', jid: '5511999990001@s.whatsapp.net', apelido: 'Paula Exemplo', tipo_jid: 'contato', destino_tipo: 'agente', destino_id: 1, destino_nome: 'Assistente do dono', autorizada: true, responder_sempre: false, criada_em: iso(9000), ultima_mensagem_em: iso(30), limite_diario_usd: null, custo_hoje: 0.1, custo_mes: 2.3 };
      void consulta;
      return undefined;
  }
}
