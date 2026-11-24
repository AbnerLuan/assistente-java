package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.conversas.ExibicaoDeMensagem;
import br.com.confirmia.assistente.base.tempo.FromIsoFormat;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * A montagem do request ao provedor a partir do banco (pedido.py, menos de_teste, que é da spec 13). Só leituras rápidas: roda sob
 * o lock da conversa. Toda leitura é da conversa do pedido ({@code WHERE conversa_id = ?}, garantia 3); o número e o atendente
 * vêm do {@code numero_id} da própria conversa. As datas do banco são hora local sem fuso: o offset entra só na saída.
 */
@Component
@NoPerfilAtendimento
public class MontagemDoPedido {

	public static final int VERSAO_CONTRATO = 1;
	public static final int JANELA_MENSAGENS = 30;
	public static final int JANELA_HORAS = 24;
	private static final Map<String, String> AUTORES = Map.of("user", "cliente", "atendente", "atendente", "assistant", "ia");

	/** A mensagem montada: o request do contrato (na ordem do Python) e o id de novas_a_partir_de. */
	public record Montado(Map<String, Object> pedido, long novasId) {
	}

	/** O tipo e o texto de uma mensagem do banco. */
	public record TipoETexto(String tipo, String texto) {
	}

	private record Linha(long id, String papel, String conteudo, String autorNome, String criadoEm) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final HorarioComercial horario;

	MontagemDoPedido(JdbcClient jdbc, Clock relogio, HorarioComercial horario) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.horario = horario;
	}

	/** telefone_para_empresa: só dígitos e, no celular brasileiro de 12 dígitos (55 + DDD + 8 dígitos 6-9), o nono dígito. */
	public static String telefoneParaEmpresa(Object telefone) {
		String digitos = telefone == null ? "" : String.valueOf(telefone).replaceAll("[^0-9]", "");
		if (digitos.length() == 12 && digitos.startsWith("55") && digitos.charAt(2) != '0' && digitos.charAt(3) != '0'
				&& "6789".indexOf(digitos.charAt(4)) >= 0) {
			return digitos.substring(0, 4) + "9" + digitos.substring(4);
		}
		return digitos;
	}

	/** com_offset: a hora local no fuso dado, com offset, em segundos. Lança RuntimeException como o fromisoformat. */
	public static String comOffset(String momento, ZoneId zona) {
		FromIsoFormat.Momento lido = FromIsoFormat.ler(momento);
		LocalDateTime local = lido.comFuso() ? FromIsoFormat.noFuso(lido, zona) : lido.local();
		ZonedDateTime zoned = ZonedDateTime.of(local, zona);
		int total = zoned.getOffset().getTotalSeconds();
		String sinal = total < 0 ? "-" : "+";
		int abs = Math.abs(total);
		String offset = String.format("%s%02d:%02d", sinal, abs / 3600, abs % 3600 / 60) + (abs % 60 != 0 ? String.format(":%02d", abs % 60) : "");
		return Tempo.formatar(local) + offset;
	}

	public Long ultimaDoCliente(long conversaId) {
		return jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ? AND papel = 'user' ORDER BY id DESC LIMIT 1")
				.param(conversaId).query(Long.class).optional().orElse(null);
	}

	/** Do cliente e do atendente, o marcador vira o tipo; da IA, texto. Áudio não transcrito vai com o texto vazio. */
	public static TipoETexto tipoETexto(Map<String, Object> m) {
		String papel = (String) m.get("papel");
		String conteudo = (String) m.get("conteudo");
		String tipo = "texto";
		String texto = conteudo;
		if ("user".equals(papel) || "atendente".equals(papel)) {
			var exibicao = ExibicaoDeMensagem.paraExibicao(conteudo, papel, false, false);
			tipo = exibicao.tipo();
			texto = exibicao.texto();
		}
		if ("audio".equals(tipo) && PythonTexto.strip(texto).equals(EstadoDaConversa.NAO_TRANSCRITO)) {
			texto = "";
		}
		return new TipoETexto(tipo, texto);
	}

	private static boolean recente(Linha m, LocalDateTime corte) {
		try {
			return m.criadoEm() != null && !FromIsoFormat.ler(m.criadoEm()).local().isBefore(corte);
		}
		catch (IllegalArgumentException invalido) {
			return false;
		}
	}

	/**
	 * O request e o id de novas_a_partir_de. A janela termina sempre na mensagem do cliente {@code ultimaMsgClienteId}, mesmo que o
	 * atendente já tenha respondido depois dela. IllegalArgumentException (o ValueError) se o jid não tem telefone ou a mensagem não
	 * é da conversa.
	 */
	public Montado montar(long conversaId, ConfigDoAtendimento.Config config, String pedidoId, String modo, long ultimaMsgClienteId) {
		record Conversa(String jid, String apelido, long numeroId) {
		}
		Conversa conversa = jdbc.sql("SELECT jid, apelido, numero_id FROM conversa WHERE id = ?").param(conversaId)
				.query((rs, i) -> new Conversa(rs.getString("jid"), rs.getString("apelido"), rs.getLong("numero_id"))).optional()
				.orElseThrow(() -> new IllegalArgumentException("conversa " + conversaId + " inexistente"));
		String telefone = Jids.telefoneDoJid(conversa.jid());
		if (telefone == null) {
			throw new IllegalArgumentException("conversa " + conversaId + " sem telefone no jid");
		}
		String agora = Tempo.agora(relogio);
		List<Linha> linhas = new ArrayList<>(jdbc.sql("SELECT id, papel, conteudo, autor_nome, criado_em FROM mensagem "
				+ "WHERE conversa_id = ? AND id <= ? ORDER BY id DESC LIMIT ?").params(conversaId, ultimaMsgClienteId, JANELA_MENSAGENS)
				.query((rs, i) -> new Linha(rs.getLong("id"), rs.getString("papel"), rs.getString("conteudo"), rs.getString("autor_nome"),
						rs.getString("criado_em")))
				.list());
		Collections.reverse(linhas);
		if (linhas.isEmpty() || linhas.getLast().id() != ultimaMsgClienteId) {
			throw new IllegalArgumentException("mensagem " + ultimaMsgClienteId + " fora da conversa " + conversaId);
		}
		int ultimaOutra = -1;
		for (int i = 0; i < linhas.size(); i++) {
			if (!"user".equals(linhas.get(i).papel())) {
				ultimaOutra = i;
			}
		}
		long novasId = linhas.get(ultimaOutra + 1).id();
		LocalDateTime corte = LocalDateTime.parse(agora).minus(Duration.ofHours(JANELA_HORAS));
		ZoneId zona = relogio.getZone();
		var mensagens = new ArrayList<Map<String, Object>>();
		for (Linha m : linhas) {
			if (m.id() < novasId && !recente(m, corte)) {
				continue;
			}
			TipoETexto tt = tipoETexto(Map.of("papel", m.papel(), "conteudo", m.conteudo() == null ? "" : m.conteudo()));
			var item = new LinkedHashMap<String, Object>();
			item.put("id", "m-" + m.id());
			item.put("autor", AUTORES.get(m.papel()));
			item.put("tipo", tt.tipo());
			item.put("texto", tt.texto());
			item.put("enviada_em", comOffset(m.criadoEm() == null || m.criadoEm().isEmpty() ? agora : m.criadoEm(), zona));
			mensagens.add(item);
		}
		record DoNumero(String apelido, String telefone) {
		}
		DoNumero numero = jdbc.sql("SELECT apelido, telefone FROM numero WHERE id = ?").param(conversa.numeroId())
				.query((rs, i) -> new DoNumero(rs.getString("apelido"), rs.getString("telefone"))).optional().orElse(null);
		var atendente = new LinkedHashMap<String, Object>();
		atendente.put("numero_id", "n-" + conversa.numeroId());
		if (numero != null && numero.apelido() != null && !numero.apelido().isEmpty()) {
			atendente.put("nome", numero.apelido());
		}
		String telefoneNumero = numero == null || numero.telefone() == null ? "" : numero.telefone().replaceAll("[^0-9]", "");
		if (!telefoneNumero.isEmpty()) {
			atendente.put("telefone", telefoneParaEmpresa(telefoneNumero));
		}
		var cliente = new LinkedHashMap<String, Object>();
		cliente.put("telefone", telefoneParaEmpresa(telefone));
		String comNome = jdbc.sql("SELECT autor_nome FROM mensagem WHERE conversa_id = ? AND papel = 'user' "
				+ "AND coalesce(autor_nome, '') != '' ORDER BY id DESC LIMIT 1").param(conversaId).query(String.class).optional()
				.orElse(null);
		String nome = comNome != null ? comNome : conversa.apelido();
		if (nome != null && !nome.isEmpty()) {
			cliente.put("nome_whatsapp", nome);
		}
		var contexto = new LinkedHashMap<String, Object>();
		contexto.put("dentro_do_horario", horario.dentroAgora(config));
		contexto.put("fuso", config.fuso());
		var pedido = new LinkedHashMap<String, Object>();
		pedido.put("versao", VERSAO_CONTRATO);
		pedido.put("pedido_id", pedidoId);
		pedido.put("modo", modo);
		pedido.put("enviado_em", comOffset(agora, zona));
		var conv = new LinkedHashMap<String, Object>();
		conv.put("id", "c-" + conversaId);
		conv.put("canal", "whatsapp");
		pedido.put("conversa", conv);
		pedido.put("atendente", atendente);
		pedido.put("cliente", cliente);
		pedido.put("contexto", contexto);
		pedido.put("mensagens", mensagens);
		pedido.put("novas_a_partir_de", "m-" + novasId);
		return new Montado(pedido, novasId);
	}
}
