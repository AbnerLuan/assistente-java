package br.com.confirmia.assistente.atendimento.indicadores;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.HorarioComercial;
import br.com.confirmia.assistente.atendimento.Modos;
import br.com.confirmia.assistente.atendimento.Realertas;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.indicadores.SaudeESombra.NumeroLinha;
import br.com.confirmia.assistente.atendimento.indicadores.SaudeESombra.Pedido;
import br.com.confirmia.assistente.nucleo.ArredondamentoDoPython;
import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

/**
 * O cálculo dos indicadores do período (indicadores.py:137-512 e :569-589), em memória sobre as linhas lidas. Datas do banco são
 * hora local do processo, que aqui é a zona do {@link Clock} (D4 da spec 15). A ordem das operações é a do Python, porque ela muda
 * o resultado (D11): o primeiro por id, o último pedido por id, o {@code encerrada} em qualquer hora.
 *
 * Definições (as do "Como funciona" do painel):
 * <ul>
 * <li>rodada: mensagens seguidas do cliente, da primeira depois de uma que não é dele até a próxima da IA ou do atendente (a
 * resposta). Conta no dia em que começou. Sem resposta até 30 dias depois do fim do período, é "sem resposta", a não ser que o
 * último pedido real dela tenha terminado com {@code nao_responder} (aí a rodada sai de todas as contas);</li>
 * <li>resolvida pela IA: conversa atendida com resposta da IA e sem passagem para {@code humano} nem mensagem do atendente no
 * período, sobre as conversas atendidas com a IA ligada.</li>
 * </ul>
 */
@Component
@NoPerfilAtendimento
public class CalculoDosIndicadores {

	static final int SEM_RESPOSTA_MIN = SemRespostaAgora.SEM_RESPOSTA_MIN;

	private record Msg(long id, String papel, MomentoDoBanco em) {
	}

	private record Evento(String tipo, String para, String origem, String dadosJson, MomentoDoBanco em) {
	}

	private record ConversaLinha(long id, long numeroId, String criadaEm) {
	}

	private record Cel(LocalDate dia, long numeroId) {
	}

	/** O que se soma num dia de um número (a linha do CSV); os totais juntam as células. */
	static final class Celula {

		final Set<Long> conversas = new HashSet<>();
		int contatosNovos;
		int mensagens;
		int rodadas;
		int respondidasIa;
		int respondidasColaborador;
		int semResposta;
		final List<Double> temposIa = new ArrayList<>();
		final List<Double> temposColaborador = new ArrayList<>();
		final Set<Long> conversasComIa = new HashSet<>();
		final Set<Long> conversasComColaborador = new HashSet<>();
		int foraRodadas;
		int foraRespondidas;
		final Map<String, Integer> transferencias = new LinkedHashMap<>();
		final List<Double> esperas = new ArrayList<>();
		int transferenciasSemResposta;
		int transferenciasComRealerta;

		void somar(Celula o) {
			conversas.addAll(o.conversas);
			contatosNovos += o.contatosNovos;
			mensagens += o.mensagens;
			rodadas += o.rodadas;
			respondidasIa += o.respondidasIa;
			respondidasColaborador += o.respondidasColaborador;
			semResposta += o.semResposta;
			temposIa.addAll(o.temposIa);
			temposColaborador.addAll(o.temposColaborador);
			conversasComIa.addAll(o.conversasComIa);
			conversasComColaborador.addAll(o.conversasComColaborador);
			foraRodadas += o.foraRodadas;
			foraRespondidas += o.foraRespondidas;
			o.transferencias.forEach((k, v) -> transferencias.merge(k, v, Integer::sum));
			esperas.addAll(o.esperas);
			transferenciasSemResposta += o.transferenciasSemResposta;
			transferenciasComRealerta += o.transferenciasComRealerta;
		}

		int totalDeTransferencias() {
			return transferencias.values().stream().mapToInt(Integer::intValue).sum();
		}
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final HorarioComercial horario;
	private final Modos modos;
	private final ConfigDoAtendimento configs;
	private final SaudeESombra saudeESombra;

	CalculoDosIndicadores(JdbcClient jdbc, Clock relogio, HorarioComercial horario, Modos modos, ConfigDoAtendimento configs,
			SaudeESombra saudeESombra) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.horario = horario;
		this.modos = modos;
		this.configs = configs;
		this.saudeESombra = saudeESombra;
	}

	/** {@code hoje()}: a data de {@code db.agora()}, a hora local do Clock. */
	public LocalDate hoje() {
		return LocalDate.now(relogio);
	}

	/** Os indicadores completos (a resposta de {@code GET /indicadores}), na ordem das chaves do Python. */
	public Map<String, Object> indicadores(Periodo periodo, Long numeroId) {
		var atual = new Calculo(periodo, numeroId);
		Periodo anterior = PeriodoDosIndicadores.anterior(periodo);
		var antes = new Calculo(anterior, numeroId);
		var todos = saudeESombra.numeros(null);
		var doFiltro = todos.stream().filter(n -> numeroId == null || n.id() == numeroId).toList();
		var periodoSaida = new LinkedHashMap<String, Object>();
		periodoSaida.put("desde", periodo.desde().toString());
		periodoSaida.put("ate", periodo.ate().toString());
		periodoSaida.put("dias", periodo.dias());
		var numerosSaida = new ArrayList<Map<String, Object>>();
		for (NumeroLinha n : todos) {
			var item = new LinkedHashMap<String, Object>();
			item.put("numero_id", n.id());
			item.put("apelido", n.apelido());
			numerosSaida.add(item);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("periodo", periodoSaida);
		saida.put("numero_id", numeroId);
		saida.put("numeros", numerosSaida);
		saida.putAll(atual.totais());
		saida.put("por_numero", atual.porNumero(doFiltro));
		saida.put("por_dia", atual.porDia());
		saida.put("mapa_hora", atual.mapa);
		saida.put("saude", atual.saude(doFiltro));
		saida.put("sombra", saudeESombra.sombra(periodo, numeroId));
		var anteriorSaida = new LinkedHashMap<String, Object>();
		anteriorSaida.put("desde", anterior.desde().toString());
		anteriorSaida.put("ate", anterior.ate().toString());
		anteriorSaida.putAll(antes.totais());
		saida.put("anterior", anteriorSaida);
		saida.put("sem_resposta_min", SEM_RESPOSTA_MIN);
		return saida;
	}

	/** {@code Calculo}: um período (e, opcionalmente, um número): as células por (dia, número) e os totais que não se somam por dia. */
	Calculo calcular(Periodo periodo, Long numeroId) {
		return new Calculo(periodo, numeroId);
	}

	final class Calculo {

		final LocalDate inicio;
		final LocalDate fim;
		final Long numeroId;
		private final String de;
		private final String ate;
		private final String cargaAte;
		final Map<Cel, Celula> celulas = new LinkedHashMap<>();
		final int[][] mapa = new int[7][24];
		private final Map<Long, ConversaLinha> conversas;
		private final Map<Long, ConfigDoAtendimento.Config> configsDoPeriodo;
		private final Map<Long, Predicate<ZonedDateTime>> horarios = new HashMap<>();
		private final List<Pedido> pedidos;
		private int resolvidas;
		private int baseIa;
		private boolean iaLigada;

		Calculo(Periodo periodo, Long numeroId) {
			this.inicio = periodo.desde();
			this.fim = periodo.ate();
			this.numeroId = numeroId;
			var limites = PeriodoDosIndicadores.limites(periodo);
			this.de = limites.inicio();
			this.ate = limites.fim();
			// Respostas e fins de transferência ainda contam até o horizonte depois do período
			this.cargaAte = PeriodoDosIndicadores
				.limites(new Periodo(inicio, fim.plusDays(PeriodoDosIndicadores.HORIZONTE_RESPOSTA_DIAS))).fim();
			this.conversas = conversas();
			this.configsDoPeriodo = configs.configs(numeroId);
			configsDoPeriodo.forEach((nid, cfg) -> horarios.put(nid, horario.verificador(cfg)));
			this.pedidos = saudeESombra.pedidosReais(de, cargaAte, numeroId);
			calcular();
		}

		private Celula celula(LocalDate dia, long numero) {
			return celulas.computeIfAbsent(new Cel(dia, numero), k -> new Celula());
		}

		private boolean noPeriodo(MomentoDoBanco momento) {
			LocalDate d = momento.data();
			return !d.isBefore(inicio) && !d.isAfter(fim);
		}

		// --- leituras (todas filtradas pelo número, quando há filtro) ---

		private Map<Long, ConversaLinha> conversas() {
			String filtro = numeroId == null ? "" : " AND c.numero_id = ?";
			var consulta = jdbc.sql("SELECT c.id, c.numero_id, c.criada_em FROM atendimento_conversa a JOIN conversa c "
					+ "ON c.id = a.conversa_id WHERE true" + filtro);
			if (numeroId != null) {
				consulta = consulta.param(numeroId);
			}
			var saida = new LinkedHashMap<Long, ConversaLinha>();
			consulta.query((rs, i) -> new ConversaLinha(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("criada_em")))
				.list().forEach(c -> saida.put(c.id(), c));
			return saida;
		}

		private Map<Long, List<Msg>> mensagens(String desdeTexto, String ateTexto) {
			var params = new ArrayList<Object>(List.of(desdeTexto, ateTexto));
			String filtro = "";
			if (numeroId != null) {
				filtro = " AND c.numero_id = ?";
				params.add(numeroId);
			}
			var porConversa = new LinkedHashMap<Long, List<Msg>>();
			jdbc.sql("SELECT m.id, m.conversa_id, m.papel, m.criado_em FROM mensagem m "
					+ "JOIN atendimento_conversa a ON a.conversa_id = m.conversa_id JOIN conversa c ON c.id = m.conversa_id "
					+ "WHERE m.criado_em >= ? AND m.criado_em < ?" + filtro + " ORDER BY m.conversa_id, m.id")
				.params(params).query((rs, i) -> {
					MomentoDoBanco em = MomentoDoBanco.ler(rs.getString("criado_em"));
					if (em != null) {
						porConversa.computeIfAbsent(rs.getLong("conversa_id"), k -> new ArrayList<>())
							.add(new Msg(rs.getLong("id"), rs.getString("papel"), em));
					}
					return null;
				}).list();
			return porConversa;
		}

		private Map<Long, List<Evento>> eventos(String desdeTexto, String ateTexto) {
			var params = new ArrayList<Object>(List.of(Realertas.EVENTO_REALERTA, desdeTexto, ateTexto));
			String filtro = "";
			if (numeroId != null) {
				filtro = " AND c.numero_id = ?";
				params.add(numeroId);
			}
			var porConversa = new LinkedHashMap<Long, List<Evento>>();
			jdbc.sql("SELECT e.id, e.conversa_id, e.tipo, e.para, e.origem, e.dados_json, e.criado_em FROM atendimento_evento e "
					+ "JOIN conversa c ON c.id = e.conversa_id "
					+ "WHERE e.tipo IN ('estado_alterado', ?) AND e.criado_em >= ? AND e.criado_em < ?" + filtro
					+ " ORDER BY e.conversa_id, e.id")
				.params(params).query((rs, i) -> {
					MomentoDoBanco em = MomentoDoBanco.ler(rs.getString("criado_em"));
					if (em != null) {
						porConversa.computeIfAbsent(rs.getLong("conversa_id"), k -> new ArrayList<>())
							.add(new Evento(rs.getString("tipo"), rs.getString("para"), rs.getString("origem"),
									rs.getString("dados_json"), em));
					}
					return null;
				}).list();
			return porConversa;
		}

		/** Papel da mensagem logo antes da primeira do período (null no começo da conversa). */
		private String anteriorAoPeriodo(long conversaId, long primeiroId) {
			return jdbc.sql("SELECT papel FROM mensagem WHERE conversa_id = ? AND id < ? ORDER BY id DESC LIMIT 1")
				.params(conversaId, primeiroId).query(String.class).optional().orElse(null);
		}

		// --- cálculo ---

		private Map<Long, Set<LocalDate>> diasComIa() {
			var dias = new HashMap<Long, Set<LocalDate>>();
			for (Pedido p : pedidos) {
				if (noPeriodo(p.em())) {
					dias.computeIfAbsent(p.numeroId(), k -> new HashSet<>()).add(p.em().data());
				}
			}
			LocalDate agora = hoje();
			if (!agora.isBefore(inicio) && !agora.isAfter(fim)) {
				configsDoPeriodo.forEach((nid, cfg) -> {
					if (cfg.modo() != null && modos.real(cfg.modo())) {
						dias.computeIfAbsent(nid, k -> new HashSet<>()).add(agora);
					}
				});
			}
			return dias;
		}

		private void calcular() {
			for (ConversaLinha c : conversas.values()) {
				MomentoDoBanco criada = MomentoDoBanco.ler(c.criadaEm());
				if (criada != null && noPeriodo(criada)) {
					celula(criada.data(), c.numeroId()).contatosNovos++;
				}
			}
			var mensagens = mensagens(de, cargaAte);
			var eventos = eventos(de, cargaAte);
			var pedidosPorConversa = new HashMap<Long, List<Pedido>>();
			for (Pedido p : pedidos) {
				pedidosPorConversa.computeIfAbsent(p.conversaId(), k -> new ArrayList<>()).add(p);
			}
			var diasComIa = diasComIa();
			iaLigada = diasComIa.values().stream().anyMatch(s -> !s.isEmpty());

			mensagens.forEach((conversaId, lista) -> {
				ConversaLinha conversa = conversas.get(conversaId);
				if (conversa != null) {
					mensagensDaConversa(conversa, lista, pedidosPorConversa.getOrDefault(conversaId, List.of()));
				}
			});
			eventos.forEach((conversaId, lista) -> {
				ConversaLinha conversa = conversas.get(conversaId);
				if (conversa != null) {
					transferenciasDaConversa(conversa, lista, mensagens.getOrDefault(conversaId, List.of()));
				}
			});

			// Resolvidas pela IA: conversa inteira no período, depois das mensagens e dos eventos
			mensagens.forEach((conversaId, lista) -> {
				ConversaLinha conversa = conversas.get(conversaId);
				if (conversa == null) {
					return;
				}
				var noPeriodo = lista.stream().filter(m -> noPeriodo(m.em())).toList();
				var diasDoCliente = new HashSet<LocalDate>();
				noPeriodo.stream().filter(m -> "user".equals(m.papel())).forEach(m -> diasDoCliente.add(m.em().data()));
				var diasIa = diasComIa.getOrDefault(conversa.numeroId(), Set.of());
				if (diasDoCliente.isEmpty() || diasDoCliente.stream().noneMatch(diasIa::contains)) {
					return;
				}
				baseIa++;
				boolean assistant = noPeriodo.stream().anyMatch(m -> "assistant".equals(m.papel()));
				boolean atendente = noPeriodo.stream().anyMatch(m -> "atendente".equals(m.papel()));
				boolean passou = eventos.getOrDefault(conversaId, List.of()).stream()
					.anyMatch(ev -> "estado_alterado".equals(ev.tipo()) && "humano".equals(ev.para()) && noPeriodo(ev.em()));
				if (assistant && !atendente && !passou) {
					resolvidas++;
				}
			});
		}

		private void mensagensDaConversa(ConversaLinha conversa, List<Msg> lista, List<Pedido> pedidosDela) {
			long numero = conversa.numeroId();
			Predicate<ZonedDateTime> dentro = horarios.get(numero);
			for (Msg m : lista) {
				if ("user".equals(m.papel()) && noPeriodo(m.em())) {
					Celula celula = celula(m.em().data(), numero);
					celula.mensagens++;
					celula.conversas.add(conversa.id());
					mapa[m.em().local().getDayOfWeek().getValue() - 1][m.em().local().getHour()]++;
				}
			}
			// Rodadas: a que já vinha de antes do período (a mensagem anterior é do cliente) não conta
			Msg primeira = null;
			long ultimaId = 0;
			boolean conta = false;
			boolean aberta = false;
			String anterior = null;
			if (!lista.isEmpty() && "user".equals(lista.getFirst().papel())) {
				anterior = anteriorAoPeriodo(conversa.id(), lista.getFirst().id());
			}
			for (Msg m : lista) {
				if ("user".equals(m.papel())) {
					if (!aberta) {
						aberta = true;
						primeira = m;
						conta = !"user".equals(anterior);
					}
					ultimaId = m.id();
				}
				else if (aberta) {
					fecharRodada(conversa, primeira, ultimaId, conta, m, pedidosDela, dentro);
					aberta = false;
				}
				anterior = m.papel();
			}
			if (aberta) {
				fecharRodada(conversa, primeira, ultimaId, conta, null, pedidosDela, dentro);
			}
		}

		private void fecharRodada(ConversaLinha conversa, Msg primeira, long ultimaId, boolean conta, Msg resposta,
				List<Pedido> pedidosDela, Predicate<ZonedDateTime> dentro) {
			if (!conta || !noPeriodo(primeira.em())) {
				return;
			}
			if (resposta == null) {
				// A empresa decidiu não responder: a rodada sai das contas
				Pedido ultimo = null;
				for (Pedido p : pedidosDela) {
					if (p.ultimaMsgClienteId() != null && primeira.id() <= p.ultimaMsgClienteId() && p.ultimaMsgClienteId() <= ultimaId) {
						ultimo = p;
					}
				}
				if (ultimo != null && "nao_responder".equals(ultimo.acao())) {
					return;
				}
			}
			Celula celula = celula(primeira.em().data(), conversa.numeroId());
			celula.rodadas++;
			// naive.astimezone(): a hora de parede é da zona do Clock (D4); no buraco do horário de verão e na sobreposição vale o fold=0
			boolean fora = dentro != null && !dentro.test(ZonedDateTime.ofLocal(primeira.em().local(), relogio.getZone(), null));
			if (fora) {
				celula.foraRodadas++;
			}
			if (resposta == null) {
				celula.semResposta++;
				return;
			}
			if (fora) {
				celula.foraRespondidas++;
			}
			double segundos = segundos(primeira.em(), resposta.em());
			if ("assistant".equals(resposta.papel())) {
				celula.respondidasIa++;
				celula.temposIa.add(segundos);
				celula.conversasComIa.add(conversa.id());
			}
			else {
				celula.respondidasColaborador++;
				celula.temposColaborador.add(segundos);
				celula.conversasComColaborador.add(conversa.id());
			}
		}

		private double segundos(MomentoDoBanco de, MomentoDoBanco ate) {
			return Math.max(0.0, (double) (ate.emMicros() - de.emMicros()) / 1_000_000.0);
		}

		private void transferenciasDaConversa(ConversaLinha conversa, List<Evento> eventosDela, List<Msg> mensagensDela) {
			var doAtendente = mensagensDela.stream().filter(m -> "atendente".equals(m.papel())).toList();
			for (int i = 0; i < eventosDela.size(); i++) {
				Evento ev = eventosDela.get(i);
				if (!"estado_alterado".equals(ev.tipo()) || !"humano".equals(ev.para()) || !noPeriodo(ev.em())) {
					continue;
				}
				Celula celula = celula(ev.em().data(), conversa.numeroId());
				celula.transferencias.merge(ContagemDeTransferencias.grupoDaTransferencia(ev.origem(), ev.dadosJson()), 1,
						Integer::sum);
				if (ev.origem() == null || !ContagemDeTransferencias.ESPERAM_ATENDENTE.contains(ev.origem())) {
					continue;
				}
				// Termina na primeira mensagem do atendente; a volta à IA (ou o silêncio) antes dela é transferência sem resposta
				Msg resposta = null;
				for (Msg m : doAtendente) {
					if (m.em().emMicros() >= ev.em().emMicros()) {
						resposta = m;
						break;
					}
				}
				Evento encerrada = null;
				for (Evento e : eventosDela.subList(i + 1, eventosDela.size())) {
					if ("estado_alterado".equals(e.tipo()) && ("ia".equals(e.para()) || "silenciada".equals(e.para()))) {
						encerrada = e;
						break;
					}
				}
				if (resposta != null && encerrada != null && encerrada.em().emMicros() < resposta.em().emMicros()) {
					resposta = null;
				}
				MomentoDoBanco fimDaEspera = resposta != null ? resposta.em() : (encerrada != null ? encerrada.em() : null);
				for (Evento e : eventosDela.subList(i + 1, eventosDela.size())) {
					if (Realertas.EVENTO_REALERTA.equals(e.tipo()) && e.em().emMicros() >= ev.em().emMicros()
							&& (fimDaEspera == null || e.em().emMicros() <= fimDaEspera.emMicros())) {
						celula.transferenciasComRealerta++;
						break;
					}
				}
				if (resposta == null) {
					celula.transferenciasSemResposta++;
				}
				else {
					celula.esperas.add(segundos(ev.em(), resposta.em()));
				}
			}
		}

		// --- saídas ---

		/** Cada dia do período. */
		List<LocalDate> dias() {
			var saida = new ArrayList<LocalDate>();
			for (LocalDate d = inicio; !d.isAfter(fim); d = d.plusDays(1)) {
				saida.add(d);
			}
			return saida;
		}

		Celula celulaDe(LocalDate dia, long numero) {
			Celula c = celulas.get(new Cel(dia, numero));
			return c == null ? new Celula() : c;
		}

		private Celula juntar(java.util.stream.Stream<Celula> lista) {
			var total = new Celula();
			lista.forEach(total::somar);
			return total;
		}

		/** Os blocos que também vão no período anterior, para o delta. */
		Map<String, Object> totais() {
			Celula total = juntar(celulas.values().stream());
			var volume = new LinkedHashMap<String, Object>();
			volume.put("conversas_atendidas", total.conversas.size());
			volume.put("contatos_novos", total.contatosNovos);
			volume.put("mensagens_recebidas", total.mensagens);
			var ia = new LinkedHashMap<String, Object>();
			ia.put("ligada", iaLigada);
			ia.put("conversas", baseIa);
			ia.put("resolvidas", resolvidas);
			ia.put("taxa", baseIa == 0 ? null : ArredondamentoDoPython.round((double) resolvidas / baseIa, 4));
			var ambos = new ArrayList<>(total.temposIa);
			ambos.addAll(total.temposColaborador);
			var tempos = new LinkedHashMap<String, Object>();
			tempos.put("rodadas", total.rodadas);
			tempos.put("respondidas_ia", total.respondidasIa);
			tempos.put("respondidas_colaborador", total.respondidasColaborador);
			tempos.put("sem_resposta", total.semResposta);
			tempos.put("primeira_resposta", Estatistica.tempos(ambos).paraMapa());
			tempos.put("primeira_resposta_ia", Estatistica.tempos(total.temposIa).paraMapa());
			tempos.put("primeira_resposta_colaborador", Estatistica.tempos(total.temposColaborador).paraMapa());
			tempos.put("espera_transferencia", Estatistica.tempos(total.esperas).paraMapa());
			var motivos = new ArrayList<String>(ContagemDeTransferencias.ROTULOS.keySet());
			var extras = new TreeSet<>(total.transferencias.keySet());
			extras.removeAll(ContagemDeTransferencias.ROTULOS.keySet());
			motivos.addAll(extras);
			var porMotivo = new ArrayList<Map<String, Object>>();
			for (String motivo : motivos) {
				var item = new LinkedHashMap<String, Object>();
				item.put("motivo", motivo);
				item.put("rotulo", ContagemDeTransferencias.ROTULOS.getOrDefault(motivo, motivo));
				item.put("total", total.transferencias.getOrDefault(motivo, 0));
				porMotivo.add(item);
			}
			var transferencias = new LinkedHashMap<String, Object>();
			transferencias.put("total", total.totalDeTransferencias());
			transferencias.put("por_motivo", porMotivo);
			transferencias.put("sem_resposta", total.transferenciasSemResposta);
			transferencias.put("com_realerta", total.transferenciasComRealerta);
			var fora = new LinkedHashMap<String, Object>();
			fora.put("rodadas", total.foraRodadas);
			fora.put("respondidas", total.foraRespondidas);
			var saida = new LinkedHashMap<String, Object>();
			saida.put("volume", volume);
			saida.put("ia", ia);
			saida.put("tempos", tempos);
			saida.put("transferencias", transferencias);
			saida.put("fora_do_horario", fora);
			return saida;
		}

		List<Map<String, Object>> porDia() {
			var saida = new ArrayList<Map<String, Object>>();
			for (LocalDate dia : dias()) {
				Celula celula = juntar(celulas.entrySet().stream().filter(e -> e.getKey().dia().equals(dia)).map(Map.Entry::getValue));
				var colaborador = celula.conversasComColaborador;
				var soIa = new LinkedHashSet<>(celula.conversasComIa);
				soIa.removeAll(colaborador);
				var item = new LinkedHashMap<String, Object>();
				item.put("dia", dia.toString());
				item.put("conversas", celula.conversas.size());
				// A conversa do dia que teve resposta do colaborador conta para ele; só da IA, para ela
				item.put("respondidas_colaborador", colaborador.size());
				item.put("respondidas_ia", soIa.size());
				saida.add(item);
			}
			return saida;
		}

		List<Map<String, Object>> porNumero(List<NumeroLinha> numeros) {
			var saida = new ArrayList<Map<String, Object>>();
			for (NumeroLinha n : numeros) {
				Celula celula = juntar(celulas.entrySet().stream().filter(e -> e.getKey().numeroId() == n.id()).map(Map.Entry::getValue));
				int recebidas = celula.transferencias.entrySet().stream()
					.filter(e -> !ContagemDeTransferencias.PELO_ATENDENTE.equals(e.getKey())
							&& !ContagemDeTransferencias.PELO_PAINEL.equals(e.getKey()))
					.mapToInt(Map.Entry::getValue).sum();
				var item = new LinkedHashMap<String, Object>();
				item.put("numero_id", n.id());
				item.put("apelido", n.apelido());
				item.put("conversas", celula.conversas.size());
				item.put("respondidas_ia", celula.respondidasIa);
				item.put("transferencias_recebidas", recebidas);
				item.put("primeira_resposta_colaborador", Estatistica.tempos(celula.temposColaborador).paraMapa());
				item.put("espera_transferencia", Estatistica.tempos(celula.esperas).paraMapa());
				item.put("sem_resposta", celula.semResposta);
				saida.add(item);
			}
			return saida;
		}

		Map<String, Object> saude(List<NumeroLinha> numeros) {
			return SaudeESombra.saude(pedidos.stream().filter(p -> noPeriodo(p.em())).toList(), numeros);
		}
	}
}
