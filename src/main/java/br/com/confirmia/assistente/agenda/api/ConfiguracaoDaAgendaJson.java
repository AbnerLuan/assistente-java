package br.com.confirmia.assistente.agenda.api;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.RecursoComUso;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.ServicoComUso;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.VisaoDaConfiguracao;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.tempo.HorarioSemanal;
import tools.jackson.databind.JsonNode;

/** Os DTOs das rotas {@code /api/cliente/agenda/...} (spec AG2): conversão da saída em {@code snake_case} e leitura dos corpos (parciais), com o 422 no formato de hoje. */
final class ConfiguracaoDaAgendaJson {

	/** A lista de fusos que a tela oferece (a mesma do Configurar a IA; a agenda aceita qualquer fuso válido). */
	static final List<String> FUSOS = List.of("America/Sao_Paulo", "America/Noronha", "America/Belem", "America/Fortaleza", "America/Recife",
			"America/Araguaina", "America/Maceio",
			"America/Bahia", "America/Santarem", "America/Cuiaba", "America/Campo_Grande", "America/Manaus", "America/Porto_Velho", "America/Boa_Vista",
			"America/Rio_Branco",
			"America/Eirunepe");

	private static final Set<String> CAMPOS_DA_AGENDA = Set.of("nome", "fuso", "expediente", "modo_ia", "antecedencia_min", "horizonte_dias", "passo_min",
			"ofertas",
			"max_futuros_por_contato", "ia_altera_ate_horas", "distribuicao", "sugerir_apos_faltas", "pendente_validade_min", "confirmacao_ativa",
			"confirmacao_hora",
			"lembrete_min_antes", "lista_de_espera", "texto_confirmacao", "texto_lembrete", "aviso_sem_confirmacao_hora");
	private static final Set<String> CAMPOS_DO_RECURSO = Set.of("tipo", "nome", "expediente", "ordem", "ativo");
	private static final Set<String> CAMPOS_DO_SERVICO = Set.of("nome", "duracao_min", "pausa_inicio_min", "pausa_min", "intervalo_depois_min",
			"ia_pode_marcar", "nota_para_ia", "ativo",
			"recurso_ids");
	private static final long GRANDE = Integer.MAX_VALUE;

	private ConfiguracaoDaAgendaJson() {
	}

	// --- saída ---

	static @Nullable String instante(@Nullable Instant quando, String fuso) {
		return quando == null ? null : OffsetDateTime.ofInstant(quando, ZoneId.of(fuso)).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
	}

	/** O expediente no formato do horario_json, com os sete dias (vazios quando não há faixa) e os feriados se houver. */
	static Map<String, Object> expediente(String json) {
		Map<String, Object> horario = HorarioSemanal.validarHorario(JsonDoPythonLido.ler(json == null || json.isBlank() ? "{}" : json));
		var saida = new LinkedHashMap<String, Object>();
		for (String dia : HorarioSemanal.DIAS) {
			saida.put(dia, horario.getOrDefault(dia, List.of()));
		}
		if (horario.containsKey("feriados")) {
			saida.put("feriados", horario.get("feriados"));
		}
		return saida;
	}

	static Map<String, Object> agenda(Agenda a, @Nullable Instant ligadaEm) {
		var m = new LinkedHashMap<String, Object>();
		m.put("nome", a.nome());
		m.put("fuso", a.fuso());
		m.put("expediente", expediente(a.expedienteJson()));
		m.put("ativa", a.ativa());
		m.put("ligada_em", instante(ligadaEm, a.fuso()));
		m.put("modo_ia", a.modoIa());
		m.put("antecedencia_min", a.antecedenciaMin());
		m.put("horizonte_dias", a.horizonteDias());
		m.put("passo_min", a.passoMin());
		m.put("ofertas", a.ofertas());
		m.put("max_futuros_por_contato", a.maxFuturosPorContato());
		m.put("ia_altera_ate_horas", a.iaAlteraAteHoras());
		m.put("distribuicao", a.distribuicao());
		m.put("sugerir_apos_faltas", a.sugerirAposFaltas());
		m.put("pendente_validade_min", a.pendenteValidadeMin());
		m.put("confirmacao_ativa", a.confirmacaoAtiva());
		m.put("confirmacao_hora", a.confirmacaoHora());
		m.put("lembrete_min_antes", a.lembreteMinAntes());
		m.put("lista_de_espera", a.listaDeEspera());
		m.put("texto_confirmacao", a.textoConfirmacao());
		m.put("texto_lembrete", a.textoLembrete());
		m.put("aviso_sem_confirmacao_hora", a.avisoSemConfirmacaoHora());
		return m;
	}

	static Map<String, Object> recurso(RecursoComUso r) {
		return recurso(r.recurso(), r.compromissosFuturos());
	}

	static Map<String, Object> recurso(Recurso r, long futuros) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", r.id());
		m.put("tipo", r.tipo().valor());
		m.put("nome", r.nome());
		m.put("expediente", r.expedienteJson() == null ? null : expediente(r.expedienteJson()));
		m.put("ordem", r.ordem());
		m.put("ativo", r.ativo());
		m.put("compromissos_futuros", futuros);
		return m;
	}

	static Map<String, Object> servico(ServicoComUso s) {
		return servico(s.servico(), s.compromissosFuturos());
	}

	static Map<String, Object> servico(Servico s, long futuros) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", s.id());
		m.put("nome", s.nome());
		m.put("duracao_min", s.duracaoMin());
		m.put("pausa_inicio_min", s.pausaInicioMin());
		m.put("pausa_min", s.pausaMin());
		m.put("intervalo_depois_min", s.intervaloDepoisMin());
		m.put("ia_pode_marcar", s.iaPodeMarcar());
		m.put("nota_para_ia", s.notaParaIa().isEmpty() ? null : s.notaParaIa());
		m.put("ativo", s.ativo());
		m.put("recurso_ids", s.recursoIds());
		m.put("compromissos_futuros", futuros);
		return m;
	}

	static Map<String, Object> configuracao(VisaoDaConfiguracao v) {
		var m = new LinkedHashMap<String, Object>();
		m.put("agenda", agenda(v.agenda(), v.ligadaEm()));
		m.put("recursos", v.recursos().stream().map(ConfiguracaoDaAgendaJson::recurso).toList());
		m.put("servicos", v.servicos().stream().map(ConfiguracaoDaAgendaJson::servico).toList());
		m.put("fusos", FUSOS);
		return m;
	}

	// --- entrada ---

	private static @Nullable JsonNode corpo(jakarta.servlet.http.HttpServletRequest requisicao, Erros erros) {
		JsonNode no = Pydantic.corpoJson(requisicao, erros);
		return no == null ? null : Pydantic.objeto(erros, Pydantic.loc("body"), no);
	}

	private static List<Object> loc(String campo) {
		return Pydantic.loc("body", campo);
	}

	private static @Nullable Integer inteiro(Erros erros, String campo, JsonNode no) {
		Long v = Pydantic.inteiro(erros, loc(campo), no, -GRANDE, GRANDE);
		return v == null ? null : v.intValue();
	}

	private static @Nullable Integer inteiroOuNulo(Erros erros, String campo, JsonNode no) {
		return no.isNull() ? null : inteiro(erros, campo, no);
	}

	/** Texto opcional: nulo ou vazio (depois do strip) vale "sem texto". */
	private static @Nullable String textoOuNulo(Erros erros, String campo, JsonNode no) {
		if (no.isNull()) {
			return null;
		}
		String t = Pydantic.texto(erros, loc(campo), no, true, null, null, null);
		// Só espaços (vazio depois do strip) limpa o texto: o CHECK do banco recusa texto vazio
		return t == null || t.isEmpty() ? null : t;
	}

	/** O expediente (objeto no formato do horario_json) como JSON; nulo se o campo é null (só permitido quando {@code aceitaNulo}). */
	private static @Nullable String expediente(Erros erros, JsonNode no, boolean aceitaNulo) {
		if (no.isNull() && aceitaNulo) {
			return null;
		}
		if (!no.isObject()) {
			erros.adicionar(loc("expediente"), "Input should be a valid dictionary");
			return null;
		}
		return no.toString();
	}

	/** O corpo parcial de {@code PUT /configuracao} aplicado sobre a agenda atual; nulo se houve erro (já em {@code erros}). */
	static @Nullable Agenda lerAgenda(jakarta.servlet.http.HttpServletRequest requisicao, Agenda atual, Erros erros) {
		JsonNode obj = corpo(requisicao, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String nome = atual.nome();
		String fuso = atual.fuso();
		String expediente = atual.expedienteJson();
		String modo = atual.modoIa();
		int antecedencia = atual.antecedenciaMin();
		int horizonte = atual.horizonteDias();
		int passo = atual.passoMin();
		int ofertas = atual.ofertas();
		int maxFuturos = atual.maxFuturosPorContato();
		int iaAltera = atual.iaAlteraAteHoras();
		String distribuicao = atual.distribuicao();
		Integer faltas = atual.sugerirAposFaltas();
		int validade = atual.pendenteValidadeMin();
		boolean confirmacao = atual.confirmacaoAtiva();
		String hora = atual.confirmacaoHora();
		Integer lembrete = atual.lembreteMinAntes();
		boolean espera = atual.listaDeEspera();
		String textoConfirmacao = atual.textoConfirmacao();
		String avisoHora = atual.avisoSemConfirmacaoHora();
		String textoLembrete = atual.textoLembrete();
		JsonNode no;
		if ((no = obj.get("nome")) != null) {
			String t = Pydantic.texto(erros, loc("nome"), no, true, null, null, null);
			nome = t == null ? nome : t;
		}
		if ((no = obj.get("fuso")) != null) {
			String t = Pydantic.texto(erros, loc("fuso"), no, true, null, null, null);
			fuso = t == null ? fuso : t;
		}
		if ((no = obj.get("expediente")) != null) {
			String e = expediente(erros, no, false);
			expediente = e == null ? expediente : e;
		}
		if ((no = obj.get("modo_ia")) != null) {
			String t = Pydantic.texto(erros, loc("modo_ia"), no, true, null, null, null);
			modo = t == null ? modo : t;
		}
		if ((no = obj.get("antecedencia_min")) != null) {
			Integer v = inteiro(erros, "antecedencia_min", no);
			antecedencia = v == null ? antecedencia : v;
		}
		if ((no = obj.get("horizonte_dias")) != null) {
			Integer v = inteiro(erros, "horizonte_dias", no);
			horizonte = v == null ? horizonte : v;
		}
		if ((no = obj.get("passo_min")) != null) {
			Integer v = inteiro(erros, "passo_min", no);
			passo = v == null ? passo : v;
		}
		if ((no = obj.get("ofertas")) != null) {
			Integer v = inteiro(erros, "ofertas", no);
			ofertas = v == null ? ofertas : v;
		}
		if ((no = obj.get("max_futuros_por_contato")) != null) {
			Integer v = inteiro(erros, "max_futuros_por_contato", no);
			maxFuturos = v == null ? maxFuturos : v;
		}
		if ((no = obj.get("ia_altera_ate_horas")) != null) {
			Integer v = inteiro(erros, "ia_altera_ate_horas", no);
			iaAltera = v == null ? iaAltera : v;
		}
		if ((no = obj.get("distribuicao")) != null) {
			String t = Pydantic.texto(erros, loc("distribuicao"), no, true, null, null, null);
			distribuicao = t == null ? distribuicao : t;
		}
		if ((no = obj.get("sugerir_apos_faltas")) != null) {
			faltas = no.isNull() ? null : inteiroOuAtual(erros, "sugerir_apos_faltas", no, faltas);
		}
		if ((no = obj.get("pendente_validade_min")) != null) {
			Integer v = inteiro(erros, "pendente_validade_min", no);
			validade = v == null ? validade : v;
		}
		if ((no = obj.get("confirmacao_ativa")) != null) {
			Boolean b = Pydantic.booleano(erros, loc("confirmacao_ativa"), no);
			confirmacao = b == null ? confirmacao : b;
		}
		if ((no = obj.get("confirmacao_hora")) != null) {
			String t = Pydantic.texto(erros, loc("confirmacao_hora"), no, true, null, null, null);
			hora = t == null ? hora : t;
		}
		if ((no = obj.get("lembrete_min_antes")) != null) {
			lembrete = no.isNull() ? null : inteiroOuAtual(erros, "lembrete_min_antes", no, lembrete);
		}
		if ((no = obj.get("lista_de_espera")) != null) {
			Boolean b = Pydantic.booleano(erros, loc("lista_de_espera"), no);
			espera = b == null ? espera : b;
		}
		if ((no = obj.get("texto_confirmacao")) != null) {
			textoConfirmacao = textoOuNulo(erros, "texto_confirmacao", no);
		}
		if ((no = obj.get("texto_lembrete")) != null) {
			textoLembrete = textoOuNulo(erros, "texto_lembrete", no);
		}
		if ((no = obj.get("aviso_sem_confirmacao_hora")) != null) {
			String t = Pydantic.texto(erros, loc("aviso_sem_confirmacao_hora"), no, true, null, null, null);
			avisoHora = t == null ? avisoHora : t;
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS_DA_AGENDA);
		if (erros.tamanho() > antes) {
			return null;
		}
		return new Agenda(atual.id(), nome, fuso, expediente, atual.ativa(), modo, antecedencia, horizonte, passo, ofertas, maxFuturos, iaAltera, distribuicao,
				faltas, validade,
				confirmacao, hora, lembrete, espera, textoConfirmacao, textoLembrete, avisoHora);
	}

	private static @Nullable Integer inteiroOuAtual(Erros erros, String campo, JsonNode no, @Nullable Integer atual) {
		Integer v = inteiro(erros, campo, no);
		return v == null ? atual : v;
	}

	/** O recurso do corpo: no POST ({@code atual} nulo) {@code tipo} e {@code nome} são obrigatórios; no PUT o que não veio fica como está e o tipo não muda. */
	static @Nullable Recurso lerRecurso(jakarta.servlet.http.HttpServletRequest requisicao, long agendaId, @Nullable Recurso atual, int ordemPadrao,
			Erros erros) {
		JsonNode obj = corpo(requisicao, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		Tipo tipo = atual == null ? null : atual.tipo();
		String nome = atual == null ? null : atual.nome();
		String expediente = atual == null ? null : atual.expedienteJson();
		int ordem = atual == null ? ordemPadrao : atual.ordem();
		boolean ativo = atual == null || atual.ativo();
		JsonNode no;
		if ((no = obj.get("tipo")) != null) {
			String t = Pydantic.texto(erros, loc("tipo"), no, true, null, null, null);
			if (t != null) {
				Tipo lido = null;
				for (Tipo candidato : Tipo.values()) {
					if (candidato.valor().equals(t)) {
						lido = candidato;
					}
				}
				if (lido == null) {
					erros.adicionar(loc("tipo"), "Input should be 'profissional', 'sala' or 'equipamento'");
				}
				else if (atual != null && lido != atual.tipo()) {
					erros.adicionar(loc("tipo"), "o tipo não muda depois de criado");
				}
				else {
					tipo = lido;
				}
			}
		}
		else if (atual == null) {
			Pydantic.faltando(erros, loc("tipo"));
		}
		if ((no = obj.get("nome")) != null) {
			String t = Pydantic.texto(erros, loc("nome"), no, true, null, null, null);
			nome = t == null ? nome : t;
		}
		else if (atual == null) {
			Pydantic.faltando(erros, loc("nome"));
		}
		if ((no = obj.get("expediente")) != null) {
			expediente = expediente(erros, no, true);
		}
		if ((no = obj.get("ordem")) != null) {
			Integer v = inteiro(erros, "ordem", no);
			ordem = v == null ? ordem : v;
		}
		if ((no = obj.get("ativo")) != null) {
			Boolean b = Pydantic.booleano(erros, loc("ativo"), no);
			ativo = b == null ? ativo : b;
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS_DO_RECURSO);
		if (erros.tamanho() > antes || tipo == null || nome == null) {
			return null;
		}
		return new Recurso(atual == null ? null : atual.id(), agendaId, tipo, nome, expediente, ordem, ativo);
	}

	/** O serviço do corpo: no POST {@code nome} e {@code duracao_min} são obrigatórios; no PUT o que não veio fica como está. */
	static @Nullable Servico lerServico(jakarta.servlet.http.HttpServletRequest requisicao, long agendaId, @Nullable Servico atual, Erros erros) {
		JsonNode obj = corpo(requisicao, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String nome = atual == null ? null : atual.nome();
		Integer duracao = atual == null ? null : atual.duracaoMin();
		Integer pausaInicio = atual == null ? null : atual.pausaInicioMin();
		Integer pausa = atual == null ? null : atual.pausaMin();
		int intervalo = atual == null ? 0 : atual.intervaloDepoisMin();
		boolean iaPode = atual == null || atual.iaPodeMarcar();
		String nota = atual == null ? "" : atual.notaParaIa();
		boolean ativo = atual == null || atual.ativo();
		List<Long> recursoIds = atual == null ? List.of() : atual.recursoIds();
		JsonNode no;
		if ((no = obj.get("nome")) != null) {
			String t = Pydantic.texto(erros, loc("nome"), no, true, null, null, null);
			nome = t == null ? nome : t;
		}
		else if (atual == null) {
			Pydantic.faltando(erros, loc("nome"));
		}
		if ((no = obj.get("duracao_min")) != null) {
			Integer v = inteiro(erros, "duracao_min", no);
			duracao = v == null ? duracao : v;
		}
		else if (atual == null) {
			Pydantic.faltando(erros, loc("duracao_min"));
		}
		if ((no = obj.get("pausa_inicio_min")) != null) {
			pausaInicio = inteiroOuNulo(erros, "pausa_inicio_min", no);
		}
		if ((no = obj.get("pausa_min")) != null) {
			pausa = inteiroOuNulo(erros, "pausa_min", no);
		}
		if ((no = obj.get("intervalo_depois_min")) != null) {
			Integer v = inteiro(erros, "intervalo_depois_min", no);
			intervalo = v == null ? intervalo : v;
		}
		if ((no = obj.get("ia_pode_marcar")) != null) {
			Boolean b = Pydantic.booleano(erros, loc("ia_pode_marcar"), no);
			iaPode = b == null ? iaPode : b;
		}
		if ((no = obj.get("nota_para_ia")) != null) {
			String t = textoOuNulo(erros, "nota_para_ia", no);
			nota = t == null ? "" : t;
		}
		if ((no = obj.get("ativo")) != null) {
			Boolean b = Pydantic.booleano(erros, loc("ativo"), no);
			ativo = b == null ? ativo : b;
		}
		if ((no = obj.get("recurso_ids")) != null) {
			if (!no.isArray()) {
				erros.adicionar(loc("recurso_ids"), "Input should be a valid list");
			}
			else {
				var ids = new ArrayList<Long>();
				int i = 0;
				for (JsonNode item : no) {
					Long id = Pydantic.inteiro(erros, Pydantic.loc("body", "recurso_ids", i++), item, 1, Long.MAX_VALUE);
					if (id != null && !ids.contains(id)) {
						ids.add(id);
					}
				}
				recursoIds = ids;
			}
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS_DO_SERVICO);
		if (erros.tamanho() > antes || nome == null || duracao == null) {
			return null;
		}
		return new Servico(atual == null ? null : atual.id(), agendaId, nome, duracao, pausaInicio, pausa, intervalo, iaPode, nota, ativo, recursoIds);
	}
}
