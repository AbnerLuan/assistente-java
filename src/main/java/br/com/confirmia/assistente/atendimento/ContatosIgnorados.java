package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * Os números que a IA não responde (spec G, G3): um contato marcado para um número conectado. A mensagem continua chegando e fica na conversa; só a IA
 * não responde, e o contato fica fora das métricas da IA, da retomada e do envio em massa (D7). A tabela é {@code contato_ignorado} (V35), por cliente
 * (RLS) e por {@code numero_id}; nenhuma consulta olha só o contato (garantia 2).
 *
 * <p>
 * O contato casa pela forma comparável: telefone com DDI, sem o sufixo do jid, e o celular brasileiro com ou sem o nono dígito dá a mesma chave (o jid de
 * muitos celulares vem sem o 9). O mesmo texto da chave vale no SQL ({@link #chaveSql}), para as consultas que excluem os ignorados de uma lista.
 */
@Component
@NoPerfilAtendimento
@EnableConfigurationProperties(PropriedadesDaRespostaRestrita.class)
public class ContatosIgnorados {

	private static final Logger log = LoggerFactory.getLogger(ContatosIgnorados.class);

	/** O limite de contatos ignorados por número conectado. */
	public static final int LIMITE_POR_NUMERO = 200;
	public static final int LIMITE_DO_APELIDO = 60;
	public static final String TIPO_DO_EVENTO = "ignorado_pela_lista";
	public static final String TEXTO_DO_EVENTO = "IA desligada para este contato";
	/** Base da chave do trava de aviso (advisory lock) por número: fica longe dos ids de número. */
	private static final long CHAVE_DO_TRAVAO = 7_350_000_000_000L;
	public static final String CONTATO = "contato";
	public static final String APELIDO = "apelido";

	private static final Pattern SO_DIGITOS = Pattern.compile("[0-9]+");
	private static final Pattern LID = Pattern.compile("[0-9]{1,30}@lid");
	private static final Pattern SEPARADORES = Pattern.compile("[\\s().+-]");
	private static final Pattern NONO_DIGITO = Pattern.compile("^(55[0-9]{2})9([0-9]{8})$");
	private static final String DDI_BRASIL = "55";
	private static final Pattern FORMA_GUARDADA = Pattern.compile("[0-9]{8,20}|[0-9]{1,30}@lid");

	/** Uma linha de {@code contato_ignorado}. */
	public record Ignorado(long numeroId, String contato, @Nullable String apelido, String criadoEm, String criadoPor) {
	}

	/** O contato ou o apelido não servem: {@code campo} ("contato" ou "apelido") e a mensagem para ele (422 do painel). */
	public static class Invalido extends IllegalArgumentException {

		private final String campo;
		private final String mensagem;

		public Invalido(String campo, String mensagem) {
			super(mensagem);
			this.campo = campo;
			this.mensagem = mensagem;
		}

		public String campo() {
			return campo;
		}

		public String mensagem() {
			return mensagem;
		}
	}

	/** O contato já está na lista deste número (com ou sem o nono dígito). */
	public static class Repetido extends IllegalStateException {

		public static final String MENSAGEM = "Este número já está na lista.";

		public Repetido() {
			super(MENSAGEM);
		}
	}

	/** O número já tem {@link #LIMITE_POR_NUMERO} contatos. */
	public static class ListaCheia extends IllegalStateException {

		public static final String MENSAGEM = "A lista está cheia: são no máximo " + LIMITE_POR_NUMERO + " números por WhatsApp conectado.";

		public ListaCheia() {
			super(MENSAGEM);
		}
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final EstadoDaConversa estado;
	/** Spec RT: os números em teste e os únicos telefones a que cada um responde. */
	private final Map<Long, Set<String>> restritos;

	ContatosIgnorados(JdbcClient jdbc, Clock relogio, EstadoDaConversa estado, PropriedadesDaRespostaRestrita restrita) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.estado = estado;
		this.restritos = restrita.porNumero();
		restritos.forEach((numeroId, telefones) -> log.info("Atendimento: número {} em teste, responde só a {} telefone(s)", numeroId, telefones.size()));
	}

	// --- validação (sem banco) ---

	/**
	 * O contato como a tabela o guarda: só dígitos com DDI ("5511999998888") ou "&lt;id&gt;@lid". Quem digita sem DDI é do Brasil (DDD obrigatório); jid de
	 * pessoa ({@code ...@s.whatsapp.net}) vale. Invalido com a mensagem para o campo.
	 */
	public static String normalizar(@Nullable String bruto) {
		String limpo = bruto == null ? "" : bruto.strip().toLowerCase(java.util.Locale.ROOT);
		// "+" na frente: o número já traz o código do país (nada de padrão Brasil)
		boolean comDdi = limpo.startsWith("+");
		if (LID.matcher(limpo).matches()) {
			return limpo;
		}
		if (limpo.endsWith("@s.whatsapp.net")) {
			limpo = limpo.substring(0, limpo.length() - "@s.whatsapp.net".length());
		}
		String digitos = SEPARADORES.matcher(limpo).replaceAll("");
		if (digitos.isEmpty()) {
			throw new Invalido(CONTATO, "Informe o número com DDD.");
		}
		if (!SO_DIGITOS.matcher(digitos).matches()) {
			throw new Invalido(CONTATO, "O número só pode ter dígitos, DDD e, se for de fora do Brasil, o código do país.");
		}
		if (digitos.length() <= 9 && !comDdi) {
			throw new Invalido(CONTATO, "Informe o DDD junto com o número.");
		}
		// Sem DDI (DDD + número do Brasil): o padrão é o Brasil
		if (digitos.length() <= 11 && !comDdi) {
			digitos = DDI_BRASIL + digitos;
		}
		if (digitos.length() > 15) {
			throw new Invalido(CONTATO, "Número grande demais: confira os dígitos.");
		}
		if (digitos.startsWith(DDI_BRASIL)) {
			validarBrasil(digitos.substring(DDI_BRASIL.length()));
		}
		else if (digitos.length() < 8) {
			throw new Invalido(CONTATO, "Número curto demais: confira o código do país e os dígitos.");
		}
		return digitos;
	}

	private static void validarBrasil(String nacional) {
		if (nacional.length() != 10 && nacional.length() != 11) {
			throw new Invalido(CONTATO, "Número do Brasil: DDD e 8 ou 9 dígitos, por exemplo (11) 99999-8888.");
		}
		int ddd = Integer.parseInt(nacional.substring(0, 2));
		if (ddd < 11) {
			throw new Invalido(CONTATO, "DDD inválido: confira os dois primeiros dígitos.");
		}
		if (nacional.length() == 11 && nacional.charAt(2) != '9') {
			throw new Invalido(CONTATO, "Celular do Brasil começa com 9 depois do DDD.");
		}
	}

	/** O apelido limpo (sem quebra de linha nem controle); vazio quando não há apelido (o banco guarda nulo). Invalido se passa de 60 caracteres. */
	public static String normalizarApelido(@Nullable String bruto) {
		if (bruto == null || bruto.isBlank()) {
			return "";
		}
		if (bruto.strip().codePointCount(0, bruto.strip().length()) > LIMITE_DO_APELIDO) {
			throw new Invalido(APELIDO, "O apelido tem no máximo " + LIMITE_DO_APELIDO + " caracteres.");
		}
		return Jids.limparNome(bruto);
	}

	// --- a chave no SQL ---

	/** A forma comparável de uma coluna ou expressão de contato ou jid, em SQL: sem o sufixo de pessoa e com o celular brasileiro sem o nono dígito. */
	public static String chaveSql(String expressao) {
		return "regexp_replace(regexp_replace(" + expressao + ", '@s\\.whatsapp\\.net$', ''), '^(55[0-9]{2})9([0-9]{8})$', '\\1\\2')";
	}

	/** O trecho de SQL verdadeiro quando a conversa {@code alias} (numero_id e jid) está na lista do número. */
	public static String comIgnorados(String alias) {
		return "EXISTS (SELECT 1 FROM contato_ignorado ig WHERE ig.numero_id = " + alias + ".numero_id AND " + chaveSql("ig.contato") + " = "
				+ chaveSql(alias + ".jid") + ")";
	}

	/** O trecho de WHERE que fica só com quem a IA responde: a conversa {@code alias} (numero_id e jid) não está na lista do número. */
	public static String semIgnorados(String alias) {
		return "NOT " + comIgnorados(alias);
	}

	/**
	 * O trecho de WHERE que tira os contatos fora da restrição (spec RT), para as listas escolhidas por SQL, que não passam por {@link #ignorado}. Sem número
	 * restrito é verdadeiro. Os valores vêm da configuração, só com dígitos ({@link PropriedadesDaRespostaRestrita}).
	 */
	public String semRestritos(String alias) {
		var trechos = new ArrayList<String>();
		restritos.forEach((numeroId, telefones) -> trechos.add("(" + alias + ".numero_id <> " + numeroId + " OR " + chaveSql(alias + ".jid") + " IN ("
				+ telefones.stream().map(t -> "'" + semNonoDigito(t) + "'").collect(Collectors.joining(", ")) + "))"));
		return trechos.isEmpty() ? "true" : "(" + String.join(" AND ", trechos) + ")";
	}

	// --- consulta e escrita ---

	/** A IA não responde a este contato (jid do webhook)? Está na lista do número ou o número está restrito a outros telefones (spec RT). */
	public boolean ignorado(long numeroId, String jid) {
		return restrito(numeroId, jid) || naLista(numeroId, jid);
	}

	/** O número só responde a alguns telefones e este contato não é um deles. Contato sem telefone (só LID) fica de fora. */
	public boolean restrito(long numeroId, String jid) {
		Set<String> liberados = restritos.get(numeroId);
		if (liberados == null) {
			return false;
		}
		String telefone = Jids.telefoneDoJid(jid);
		return telefone == null || liberados.stream().noneMatch(t -> semNonoDigito(t).equals(semNonoDigito(telefone)));
	}

	/** O mesmo que {@link #chaveSql}, para um telefone só com dígitos. */
	private static String semNonoDigito(String telefone) {
		return NONO_DIGITO.matcher(telefone).replaceFirst("$1$2");
	}

	private boolean naLista(long numeroId, String jid) {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM contato_ignorado ig WHERE ig.numero_id = ? AND " + chaveSql("ig.contato") + " = " + chaveSql("?::text")
				+ ")").params(numeroId, jid).query(Boolean.class).single();
	}

	/** A IA não responde ao contato desta conversa (pelo id)? Conferido sob o lock antes de cada envio da IA. */
	public boolean ignoradaDaConversa(long conversaId) {
		record Contato(long numeroId, String jid) {
		}
		return jdbc.sql("SELECT numero_id, jid FROM conversa WHERE id = ?").param(conversaId)
				.query((rs, i) -> new Contato(rs.getLong("numero_id"), rs.getString("jid"))).optional()
				.map(c -> ignorado(c.numeroId(), c.jid())).orElse(false);
	}

	/** A lista do número; o apelido é o da marca ou, na falta, o da conversa do contato. */
	public List<Ignorado> listar(long numeroId) {
		return jdbc.sql("SELECT i.numero_id, i.contato, coalesce(i.apelido, (SELECT c.apelido FROM conversa c WHERE c.numero_id = i.numero_id AND "
				+ chaveSql("c.jid") + " = " + chaveSql("i.contato") + " LIMIT 1)) AS apelido, i.criado_em, i.criado_por "
				+ "FROM contato_ignorado i WHERE i.numero_id = ? ORDER BY i.criado_em DESC, i.contato")
				.param(numeroId)
				.query((rs, i) -> new Ignorado(rs.getLong("numero_id"), rs.getString("contato"), rs.getString("apelido"), rs.getString("criado_em"),
						rs.getString("criado_por")))
				.list();
	}

	/**
	 * Inclui o contato (já normalizado) na lista do número. {@link Repetido} se já está (com ou sem o nono dígito); {@link ListaCheia} no limite. A conversa
	 * dele que tinha uma resposta agendada perde o pedido (a IA não responde mais) e a espera por um atendente. Uma transação só.
	 */
	public Ignorado incluir(long numeroId, String contato, String apelido, String criadoPor) {
		return estado.emTransacao(() -> {
			// Serializa as inclusões do mesmo número: o limite de 200 e o "repetido com ou sem o 9" não passam em duas transações ao mesmo tempo
			jdbc.sql("SELECT pg_advisory_xact_lock(?)").param(CHAVE_DO_TRAVAO + numeroId).query().singleRow();
			boolean repetido = jdbc.sql("SELECT EXISTS (SELECT 1 FROM contato_ignorado ig WHERE ig.numero_id = ? AND " + chaveSql("ig.contato") + " = "
					+ chaveSql("?::text") + ")").params(numeroId, contato).query(Boolean.class).single();
			if (repetido) {
				throw new Repetido();
			}
			long total = jdbc.sql("SELECT count(*) FROM contato_ignorado WHERE numero_id = ?").param(numeroId).query(Long.class).single();
			if (total >= LIMITE_POR_NUMERO) {
				throw new ListaCheia();
			}
			String momento = Tempo.agora(relogio);
			try {
				jdbc.sql("INSERT INTO contato_ignorado (numero_id, contato, apelido, criado_em, criado_por) VALUES (?, ?, nullif(?, ''), ?, ?)")
						.params(numeroId, contato, apelido, momento, criadoPor).update();
			}
			catch (org.springframework.dao.DuplicateKeyException igual) {
				throw new Repetido();
			}
			// O pedido que já estava agendado (antes da marca) não pode mais sair (o agendador também confere) e ninguém fica "esperando" um contato que a IA
			// não atende: a espera e os realertas acabam aqui, como na pausa da conversa
			jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL, aguardando_humano_desde = NULL, alertas_enviados = 0, motivo_transferencia = NULL, "
					+ "atualizado_em = ? WHERE conversa_id IN "
					+ "(SELECT c.id FROM conversa c WHERE c.numero_id = ? AND " + chaveSql("c.jid") + " = " + chaveSql("?::text") + ")")
					.params(momento, numeroId, contato).update();
			return new Ignorado(numeroId, contato, apelido.isEmpty() ? null : apelido, momento, criadoPor);
		});
	}

	/** Troca o apelido de quem já está na lista (a aplicação não corrige linha: remove e inclui de novo, mantendo quem e quando). False se não está. */
	public boolean trocarApelido(long numeroId, String contato, String apelido) {
		return estado.emTransacao(() -> {
			var atual = jdbc.sql("SELECT contato, criado_em, criado_por FROM contato_ignorado WHERE numero_id = ? AND " + chaveSql("contato") + " = "
					+ chaveSql("?::text")).params(numeroId, contato)
					.query((rs, i) -> new String[]{rs.getString("contato"), rs.getString("criado_em"), rs.getString("criado_por")}).optional().orElse(null);
			if (atual == null) {
				return false;
			}
			jdbc.sql("DELETE FROM contato_ignorado WHERE numero_id = ? AND contato = ?").params(numeroId, atual[0]).update();
			jdbc.sql("INSERT INTO contato_ignorado (numero_id, contato, apelido, criado_em, criado_por) VALUES (?, ?, nullif(?, ''), ?, ?)")
					.params(numeroId, atual[0], apelido, atual[1], atual[2]).update();
			return true;
		});
	}

	/** Só a forma que a lista guarda (dígitos com DDI ou "&lt;id&gt;@lid"), a mesma que a lista devolve: sem normalizar como número do Brasil. */
	public static boolean formaGuardada(String contato) {
		return FORMA_GUARDADA.matcher(contato).matches();
	}

	/** Tira o contato da lista (pela forma que a lista mostra ou outra equivalente). False se não estava. */
	public boolean remover(long numeroId, String contato) {
		return jdbc.sql("DELETE FROM contato_ignorado WHERE numero_id = ? AND " + chaveSql("contato") + " = " + chaveSql("?::text"))
				.params(numeroId, contato).update() > 0;
	}

	/** Tira da lista só a linha criada por {@code criadoPor} (a agenda, AG7 DG7.10: o telefone que a equipe ignorou antes de a agenda o incluir fica). False se não havia essa linha. */
	public boolean removerCriadoPor(long numeroId, String contato, String criadoPor) {
		return jdbc.sql("DELETE FROM contato_ignorado WHERE numero_id = ? AND criado_por = ? AND " + chaveSql("contato") + " = " + chaveSql("?::text"))
				.params(numeroId, criadoPor, contato).update() > 0;
	}

	/** O contato da lista de uma conversa pelo jid: o telefone (só dígitos) ou o "&lt;id&gt;@lid". Invalido se o jid não é de um contato. */
	static String contatoDoJid(String jid) {
		String telefone = Jids.telefoneDoJid(jid);
		if (telefone != null) {
			return telefone;
		}
		String lid = Jids.lidDoJid(jid);
		if (lid == null) {
			throw new Invalido(CONTATO, "Esta conversa não é de um contato.");
		}
		return lid;
	}

	/**
	 * A configuração de uma conversa (apelido e "IA responde"), numa transação. {@code iaResponde} false põe o contato da conversa na lista (sem erro se já
	 * estava), true tira; null não mexe. O apelido vale na conversa e, se o contato está na lista, também nela.
	 */
	public void configurarConversa(long conversaId, long numeroId, String jid, boolean mudaApelido, String apelido, @Nullable Boolean iaResponde, String por) {
		estado.emTransacao(() -> {
			if (mudaApelido) {
				estado.definirApelido(conversaId, apelido);
				trocarApelido(numeroId, contatoDoJid(jid), apelido);
			}
			if (iaResponde != null) {
				String contato = contatoDoJid(jid);
				if (iaResponde) {
					remover(numeroId, contato);
				}
				else if (!naLista(numeroId, jid)) {
					incluir(numeroId, contato, mudaApelido ? apelido : "", por);
				}
			}
		});
	}

	/**
	 * O evento da conversa de que a mensagem do contato não gerou resposta por causa da lista (CAG3.1). Sob o lock da conversa. Só um por sequência: se o
	 * último evento da conversa já é este, não repete (o "O que aconteceu" não vira uma linha por mensagem).
	 */
	void registrarEvento(long conversaId) {
		jdbc.sql("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) "
				+ "SELECT ?, ?, NULL, NULL, 'lista', '{}', ? WHERE coalesce((SELECT e.tipo FROM atendimento_evento e WHERE e.conversa_id = ? "
				+ "ORDER BY e.id DESC LIMIT 1), '') <> ?")
				.params(conversaId, TIPO_DO_EVENTO, Tempo.agora(relogio), conversaId, TIPO_DO_EVENTO).update();
	}
}
