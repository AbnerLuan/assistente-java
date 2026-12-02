package br.com.confirmia.assistente.atendimento.indicadores;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContagemDeTransferencias;
import br.com.confirmia.assistente.atendimento.indicadores.CalculoDosIndicadores.Celula;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.agenda.AgendaNosIndicadores;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os indicadores que o dono do negócio vê no painel do cliente (spec O, O4, CAO4.2): o mesmo cálculo da Visão geral da equipe ({@link CalculoDosIndicadores}, sob o RLS: só as conversas
 * dele, sem os contatos que a IA não responde), mas só o que se diz na língua do dono. Nunca saem daqui a saúde do sistema, o p90, as falhas ou rodadas sem resposta por falha, o custo
 * em dólar, telefone, nome de contato ou texto de mensagem. O "por atendente" é uma conta à parte, só do responsável da conta.
 */
@Component
@NoPerfilAtendimento
public class IndicadoresDoCliente {

	/** Os motivos de transferência na língua do dono; o que não está aqui vira "Outro motivo". */
	static final Map<String, String> MOTIVOS = motivos();

	static final String OUTRO_MOTIVO = "Outro motivo";

	private static final List<String> COLUNAS_DO_CSV = List.of("dia", "numero", "conversas", "mensagens_recebidas", "respondidas_pela_ia",
			"respondidas_pela_equipe",
			"passadas_para_a_equipe", "espera_da_equipe_mediana_s");

	private static Map<String, String> motivos() {
		var m = new LinkedHashMap<String, String>();
		m.put("ia", "A IA achou melhor passar para uma pessoa");
		m.put("limite_hora", "Muitas mensagens em pouco tempo");
		m.put("erro_ia", "Um problema temporário impediu a IA de responder");
		m.put("muitos_turnos", "A conversa ficou longa demais para a IA");
		m.put("sem_telefone", "Não deu para identificar o telefone do contato");
		m.put("limite_custo", "O limite de uso da IA no dia foi atingido");
		m.put("nao_associado", "O contato não está cadastrado no sistema da empresa");
		m.put("falha_cadastro", "Problema no cadastro do sistema da empresa");
		m.put("pergunta_de_saude", "Pergunta que só uma pessoa da equipe deve responder");
		m.put("pre_agendamento", "O cliente quer marcar um horário");
		m.put(ContagemDeTransferencias.PELO_ATENDENTE, "Alguém da equipe assumiu escrevendo");
		m.put(ContagemDeTransferencias.PELO_PAINEL, "A equipe passou a conversa pelo painel");
		m.put("sistema", "Passada pelo sistema");
		return java.util.Collections.unmodifiableMap(m);
	}

	private final CalculoDosIndicadores calculo;
	private final SaudeESombra saudeESombra;
	private final AgendaNosIndicadores agenda;

	IndicadoresDoCliente(CalculoDosIndicadores calculo, SaudeESombra saudeESombra, AgendaNosIndicadores agenda) {
		this.calculo = calculo;
		this.saudeESombra = saudeESombra;
		this.agenda = agenda;
	}

	/** Os indicadores do período (e do número, se vier); sem número, todos os números do cliente. */
	@SuppressWarnings("NullAway") // sem número: todos os números do cliente, como a Visão geral da equipe
	Map<String, Object> indicadores(Periodo periodo, Long numeroId) {
		var calc = calculo.calcular(periodo, numeroId);
		Celula total = calc.total();
		var ia = calc.resolvidasPelaIa();

		var periodoSaida = new LinkedHashMap<String, Object>();
		periodoSaida.put("desde", periodo.desde().toString());
		periodoSaida.put("ate", periodo.ate().toString());
		periodoSaida.put("dias", periodo.dias());
		var numeros = new ArrayList<Map<String, Object>>();
		for (var n : saudeESombra.numeros(null)) {
			var item = new LinkedHashMap<String, Object>();
			item.put("numero_id", n.id());
			item.put("apelido", n.apelido());
			numeros.add(item);
		}
		var mapa = new ArrayList<List<Integer>>();
		for (int[] linha : calc.mapa) {
			mapa.add(Arrays.stream(linha).boxed().toList());
		}
		var porDia = new ArrayList<Map<String, Object>>();
		for (var dia : calc.porDia()) {
			var item = new LinkedHashMap<String, Object>();
			item.put("dia", dia.get("dia"));
			item.put("conversas", dia.get("conversas"));
			item.put("respondidas_ia", dia.get("respondidas_ia"));
			item.put("respondidas_equipe", dia.get("respondidas_colaborador"));
			porDia.add(item);
		}
		var resolvida = new LinkedHashMap<String, Object>();
		resolvida.put("ligada", ia.ligada());
		resolvida.put("conversas", ia.conversas());
		resolvida.put("resolvidas", ia.resolvidas());
		resolvida.put("taxa", ia.taxa());

		// Na ordem do painel da equipe (os conhecidos primeiro, depois os outros por nome); só os que aconteceram
		var codigos = new ArrayList<String>(ContagemDeTransferencias.ROTULOS.keySet());
		var extras = new TreeSet<>(total.transferencias.keySet());
		extras.removeAll(ContagemDeTransferencias.ROTULOS.keySet());
		codigos.addAll(extras);
		var motivos = new ArrayList<Map<String, Object>>();
		for (String codigo : codigos) {
			int vezes = total.transferencias.getOrDefault(codigo, 0);
			if (vezes > 0) {
				var item = new LinkedHashMap<String, Object>();
				item.put("motivo", codigo);
				item.put("texto", MOTIVOS.getOrDefault(codigo, OUTRO_MOTIVO));
				item.put("total", vezes);
				motivos.add(item);
			}
		}
		var transferencias = new LinkedHashMap<String, Object>();
		transferencias.put("total", total.totalDeTransferencias());
		transferencias.put("por_motivo", motivos);
		transferencias.put("conversas", total.conversasTransferidas.size());
		var espera = Estatistica.tempos(total.esperas);
		var esperaSaida = new LinkedHashMap<String, Object>();
		esperaSaida.put("mediana_s", espera.medianaS());
		esperaSaida.put("amostras", espera.amostras());

		var saida = new LinkedHashMap<String, Object>();
		saida.put("periodo", periodoSaida);
		saida.put("numero_id", numeroId);
		saida.put("numeros", numeros);
		saida.put("conversas_atendidas", total.conversas.size());
		saida.put("mapa_hora", mapa);
		saida.put("por_dia", porDia);
		saida.put("resolvidas_pela_ia", resolvida);
		saida.put("transferencias", transferencias);
		saida.put("espera_apos_transferencia", esperaSaida);
		return saida;
	}

	/** Conversas e tempo da primeira resposta de cada pessoa da equipe (só o responsável da conta recebe). */
	Map<String, Object> porAtendente(Periodo periodo, Long numeroId) {
		var calc = calculo.calcular(periodo, numeroId);
		var atendentes = new ArrayList<Map<String, Object>>();
		// Quem atendeu mais conversas primeiro; empate, pelo nome
		var ordenados = new ArrayList<>(calc.total().atendentes.entrySet());
		ordenados.sort((x, y) -> {
			int c = Integer.compare(y.getValue().conversas.size(), x.getValue().conversas.size());
			return c != 0 ? c : x.getKey().compareTo(y.getKey());
		});
		ordenados.forEach(entrada -> {
			String nome = entrada.getKey();
			var a = entrada.getValue();
			var tempos = Estatistica.tempos(a.tempos);
			var item = new LinkedHashMap<String, Object>();
			item.put("nome", nome);
			item.put("conversas", a.conversas.size());
			item.put("respostas", a.tempos.size());
			item.put("tempo_de_resposta_mediana_s", tempos.medianaS());
			atendentes.add(item);
		});
		var periodoSaida = new LinkedHashMap<String, Object>();
		periodoSaida.put("desde", periodo.desde().toString());
		periodoSaida.put("ate", periodo.ate().toString());
		periodoSaida.put("dias", periodo.dias());
		var saida = new LinkedHashMap<String, Object>();
		saida.put("periodo", periodoSaida);
		saida.put("numero_id", numeroId);
		saida.put("atendentes", atendentes);
		return saida;
	}

	/** O CSV do período para o dono: uma linha por dia e número, só com as colunas acima (sem p90, falha, custo, telefone nem nome de contato). Mesmo formato do CSV da equipe. */
	byte[] csv(Periodo periodo, Long numeroId) {
		var calc = calculo.calcular(periodo, numeroId);
		var corpo = new StringBuilder("\uFEFF");
		escrever(corpo, new ArrayList<Object>(COLUNAS_DO_CSV));
		for (LocalDate dia : calc.dias()) {
			for (var n : saudeESombra.doFiltro(numeroId)) {
				Celula celula = calc.celulaDe(dia, n.id());
				escrever(corpo,
						Arrays.asList(dia.toString(), n.apelido(), celula.conversas.size(), celula.mensagens, celula.respondidasIa,
								celula.respondidasColaborador,
								celula.totalDeTransferencias(), Estatistica.tempos(celula.esperas).medianaS()));
			}
		}
		// Spec AG8 (DG8.4): com a função da agenda ligada, as linhas da agenda vêm depois de uma linha em branco; sem ela o CSV é o de sempre, byte a byte
		// (só sem filtro de número: os indicadores da agenda são do cliente inteiro e não têm recorte por número)
		var daAgenda = numeroId == null ? agenda.linhasDoCsv(periodo.desde(), periodo.ate()) : java.util.List.<java.util.List<Object>>of();
		if (!daAgenda.isEmpty()) {
			corpo.append("\r\n");
			daAgenda.forEach(linha -> escrever(corpo, linha));
		}
		return corpo.toString().getBytes(StandardCharsets.UTF_8);
	}

	private static void escrever(StringBuilder corpo, List<Object> linha) {
		for (int i = 0; i < linha.size(); i++) {
			if (i > 0) {
				corpo.append(';');
			}
			corpo.append(CsvDosIndicadores.celula(linha.get(i)));
		}
		corpo.append("\r\n");
	}
}
