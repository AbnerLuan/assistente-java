package br.com.confirmia.assistente.conversas;

import java.math.BigInteger;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.Perfil;
import br.com.confirmia.assistente.nucleo.JsonDoPythonLido;
import br.com.confirmia.assistente.nucleo.PythonTexto;

/**
 * {@code limites_da_migracao}, {@code ultimo_id_migrado} e {@code foi_migrada} (db.py:348-450): se uma mensagem pode ter
 * vindo do histórico antigo importado de {@code MEU_NUMERO}, o único que pode ter blocos JSON. Lê {@code meta}
 * ({@code migracao_v1} e {@code migracao_v1_ultimo_id}) e a tabela opcional {@code historico_migrado}. No ATENDIMENTO
 * (sem dono) nunca casa; no PESSOAL sem a variável, o Java sobe e nada é migrado (D5, desvio consciente do Python).
 */
@Component
public class HistoricoMigrado {

	private static final Logger log = LoggerFactory.getLogger(HistoricoMigrado.class);
	private static final String CHAVE_MIGRACAO = "migracao_v1";
	private static final String CHAVE_ULTIMO_MIGRADO = "migracao_v1_ultimo_id";
	private static final Pattern DATA = Pattern.compile("([0-9]{4})-?([0-9]{2})-?([0-9]{2})"
			+ "(?:.([0-9]{2})(?::?([0-9]{2})(?::?([0-9]{2})(?:[.,]([0-9]+))?)?)?)?");
	private static final Pattern INTEIRO = Pattern.compile("[+-]?[0-9]+(_[0-9]+)*");

	/** (último id migrado, hora da migração). */
	public record Limites(long ultimoId, LocalDateTime instante) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final String meuNumero;

	HistoricoMigrado(JdbcClient jdbc, Clock relogio, Perfil perfil, @Value("${assistente.meu-numero:}") String meuNumero) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		String numero = meuNumero == null ? "" : meuNumero.strip();
		this.meuNumero = perfil.atendimento() || numero.isEmpty() ? null : numero;
		if (!perfil.atendimento() && numero.isEmpty()) {
			log.warn("MEU_NUMERO não está definido: nenhuma mensagem conta como migrada do histórico antigo");
		}
	}

	/** O jid do dono (MEU_JID); null no ATENDIMENTO e no PESSOAL sem MEU_NUMERO. */
	public String meuJid() {
		return meuNumero == null ? null : meuNumero + "@s.whatsapp.net";
	}

	/** Hora gravada por agora(); null se ilegível ou com fuso (não compara com a hora local). */
	private static LocalDateTime hora(String valor) {
		if (valor == null) {
			return null;
		}
		Matcher m = DATA.matcher(valor);
		if (!m.matches()) {
			return null;
		}
		try {
			int fracao = m.group(7) == null ? 0 : Integer.parseInt((m.group(7) + "000000").substring(0, 6));
			return LocalDateTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
					m.group(4) == null ? 0 : Integer.parseInt(m.group(4)), m.group(5) == null ? 0 : Integer.parseInt(m.group(5)),
					m.group(6) == null ? 0 : Integer.parseInt(m.group(6)), fracao * 1000);
		}
		catch (DateTimeException invalida) {
			return null;
		}
	}

	/** As linhas de meta da chave (no máximo uma); o valor pode ser null. */
	private List<String> meta(String chave) {
		return jdbc.sql("SELECT valor FROM meta WHERE chave = ?").param(chave).query((rs, n) -> rs.getString(1)).list();
	}

	/** Hora em que a migração rodou. Ilegível ou no futuro, nada é tratado como migrado. */
	private LocalDateTime instanteDaMigracao() {
		List<String> linha = meta(CHAVE_MIGRACAO);
		if (linha.isEmpty()) {
			return null;
		}
		LocalDateTime instante = hora(linha.getFirst());
		if (instante == null || instante.isAfter(LocalDateTime.now(relogio))) {
			log.warn("Chave {} ilegível ou no futuro; nenhuma mensagem é tratada como migrada", CHAVE_MIGRACAO);
			return null;
		}
		return instante;
	}

	/** Tamanho do histórico antigo que a migração copiou; 0 sem a tabela, ilegível ou fora do formato. */
	private int quantasMigradas() {
		boolean existe = jdbc.sql("SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = 'historico_migrado'")
			.query(Long.class).single() > 0;
		if (!existe) {
			return 0;
		}
		try {
			var bruto = jdbc.sql("SELECT mensagens FROM historico_migrado WHERE remetente = ?").param(meuNumero)
				.query((rs, n) -> rs.getString(1)).optional();
			if (bruto.isEmpty()) {
				return 0;
			}
			// Só uma lista de mensagens (dicts) é histórico
			Object lido = JsonDoPythonLido.ler(bruto.get());
			if (!(lido instanceof List<?> itens) || !itens.stream().allMatch(m -> m instanceof Map<?, ?>)) {
				return 0;
			}
			return itens.size();
		}
		catch (DataAccessException | JsonDoPythonLido.JsonInvalido ilegivel) {
			return 0;
		}
	}

	private Long idDaConversaPadrao() {
		return jdbc.sql("SELECT c.id FROM conversa c JOIN numero n ON n.id = c.numero_id WHERE n.principal = 1 AND c.jid = ?")
			.param(meuJid()).query(Long.class).optional().orElse(null);
	}

	/**
	 * Maior id de mensagem da conversa de MEU_JID (no número principal) vinda do histórico antigo; 0 se não houve
	 * migração, se a hora dela é ilegível ou se não havia histórico antigo. Sem o id registrado, as primeiras mensagens da
	 * conversa, no máximo tantas quantas o histórico antigo tinha, até a primeira gravada depois da migração.
	 */
	public long ultimoIdMigrado() {
		if (meuNumero == null) {
			return 0;
		}
		LocalDateTime instante = instanteDaMigracao();
		if (instante == null) {
			return 0;
		}
		List<String> registrada = meta(CHAVE_ULTIMO_MIGRADO);
		if (!registrada.isEmpty()) {
			String registrado = registrada.getFirst();
			String limpo = registrado == null ? null : PythonTexto.strip(registrado);
			if (limpo == null || !INTEIRO.matcher(limpo).matches()) {
				log.warn("Chave {} ilegível; nenhuma mensagem é tratada como migrada", CHAVE_ULTIMO_MIGRADO);
				return 0;
			}
			BigInteger valor = new BigInteger(limpo.replace("_", ""));
			return valor.signum() <= 0 ? 0 : valor.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
		}
		int quantas = quantasMigradas();
		Long padrao = idDaConversaPadrao();
		if (quantas == 0 || padrao == null) {
			return 0;
		}
		long ultimo = 0;
		var linhas = jdbc.sql("SELECT id, criado_em FROM mensagem WHERE conversa_id = ? ORDER BY id LIMIT ?")
			.params(padrao, quantas).query((rs, n) -> new Object[] { rs.getLong("id"), rs.getString("criado_em") }).list();
		for (Object[] linha : linhas) {
			if (linha[1] != null) {
				LocalDateTime criado = hora((String) linha[1]);
				if (criado == null || criado.isAfter(instante)) {
					break;
				}
			}
			ultimo = (Long) linha[0];
		}
		return ultimo;
	}

	/** (último id migrado, hora da migração), ou null se nada é tratado como migrado. */
	public Limites limitesDaMigracao() {
		long ultimo = ultimoIdMigrado();
		LocalDateTime instante = ultimo > 0 ? instanteDaMigracao() : null;
		return instante == null ? null : new Limites(ultimo, instante);
	}

	/**
	 * Se a mensagem pode ter vindo do histórico antigo. Os três critérios juntos: o id sozinho não basta (mensagem.id não
	 * tem AUTOINCREMENT), e a hora sozinha não basta (outra conversa pode ter criado_em NULL).
	 */
	public boolean foiMigrada(long mensagemId, long conversaId, String criadoEm, Limites limites) {
		if (limites == null || mensagemId > limites.ultimoId() || meuNumero == null) {
			return false;
		}
		Long padrao = idDaConversaPadrao();
		if (padrao == null || padrao != conversaId) {
			return false;
		}
		if (criadoEm == null) {
			return true;
		}
		LocalDateTime criado = hora(criadoEm);
		return criado != null && !criado.isAfter(limites.instante());
	}
}
