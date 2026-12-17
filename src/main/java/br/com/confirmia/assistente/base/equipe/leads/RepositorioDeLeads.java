package br.com.confirmia.assistente.base.equipe.leads;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * O SQL de {@code equipe.lead} (spec LD): sempre dentro da camada da equipe, aberta por quem chama ({@code ContextoDoCliente.naCamadaDaEquipe}). Nenhum nome, número ou IP vai
 * para log daqui.
 */
@Component
class RepositorioDeLeads {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String COLUNAS = "id, nome, whatsapp, nicho, volume, pagina, campanha::text AS campanha, status, motivo_perda, nota, envios, politica_versao, criado_em, "
			+ "atualizado_em, ultimo_envio_em, primeiro_contato_em, atualizado_por";

	/** O que a lista filtra: todos opcionais; {@code desde} é o corte do período (por {@code atualizado_em}). */
	record Filtro(List<String> status, @Nullable String nicho, @Nullable OffsetDateTime desde, @Nullable String busca) {
	}

	private final JdbcClient jdbc;

	RepositorioDeLeads(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static Lead ler(ResultSet rs, int linha) throws SQLException {
		return new Lead(rs.getLong("id"), rs.getString("nome"), rs.getString("whatsapp"), rs.getString("nicho"), rs.getString("volume"), rs.getString("pagina"),
				campanha(rs.getString("campanha")), rs.getString("status"), rs.getString("motivo_perda"), rs.getString("nota"), rs.getInt("envios"),
				rs.getString("politica_versao"), rs.getObject("criado_em", OffsetDateTime.class), rs.getObject("atualizado_em", OffsetDateTime.class),
				rs.getObject("ultimo_envio_em", OffsetDateTime.class),
				rs.getObject("primeiro_contato_em", OffsetDateTime.class), atualizadoPor(rs));
	}

	private static @Nullable Long atualizadoPor(ResultSet rs) throws SQLException {
		long valor = rs.getLong("atualizado_por");
		return rs.wasNull() ? null : valor;
	}

	private static Map<String, String> campanha(String json) {
		return JSON.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {
		});
	}

	private static String json(Map<String, String> campanha) {
		return JSON.writeValueAsString(campanha);
	}

	/** Serializa os envios do mesmo número (duas requisições juntas não criam duas linhas): vale até o fim da transação. */
	void travarONumero(String whatsapp) {
		jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param("lead:" + whatsapp).query().singleRow();
	}

	/** O lead mais recente deste número, com a linha travada. */
	Optional<Lead> maisRecenteDoNumero(String whatsapp) {
		return jdbc.sql("SELECT " + COLUNAS + " FROM equipe.lead WHERE whatsapp = ? ORDER BY criado_em DESC, id DESC LIMIT 1 FOR UPDATE").param(whatsapp)
				.query(RepositorioDeLeads::ler).optional();
	}

	long inserir(PedidoDeLead p, @Nullable Long membro, OffsetDateTime agora) {
		return jdbc.sql(
				"INSERT INTO equipe.lead (nome, whatsapp, nicho, volume, pagina, campanha, politica_versao, criado_em, atualizado_em, ultimo_envio_em, atualizado_por) "
						+ "VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?) RETURNING id")
				.params(java.util.Arrays.asList(p.nome(), p.whatsapp(), p.nicho(), p.volume(), p.pagina(), json(p.campanha()), p.politicaVersao(), agora, agora,
						agora, membro))
				.query(Long.class).single();
	}

	/** O mesmo número de novo (D9): os dados novos, {@code envios + 1} e o topo da lista. O que o envio novo não trouxe (faixa, campanha) fica como estava. */
	void reenviar(long id, PedidoDeLead p, OffsetDateTime agora) {
		jdbc.sql(
				"UPDATE equipe.lead SET nome = ?, nicho = ?, volume = coalesce(?, volume), pagina = ?, campanha = CASE WHEN ?::jsonb = '{}'::jsonb THEN campanha ELSE ?::jsonb END, "
						+ "politica_versao = ?, envios = envios + 1, atualizado_em = ?, ultimo_envio_em = ? WHERE id = ?")
				.params(java.util.Arrays.asList(p.nome(), p.nicho(), p.volume(), p.pagina(), json(p.campanha()), json(p.campanha()), p.politicaVersao(), agora,
						agora, id))
				.update();
	}

	Optional<Lead> travar(long id) {
		return jdbc.sql("SELECT " + COLUNAS + " FROM equipe.lead WHERE id = ? FOR UPDATE").param(id).query(RepositorioDeLeads::ler).optional();
	}

	Optional<Lead> porId(long id) {
		return jdbc.sql("SELECT " + COLUNAS + " FROM equipe.lead WHERE id = ?").param(id).query(RepositorioDeLeads::ler).optional();
	}

	void gravarMudanca(long id, String status, @Nullable String motivo, @Nullable String nota, @Nullable OffsetDateTime primeiroContato, long membro,
			OffsetDateTime agora) {
		jdbc.sql("UPDATE equipe.lead SET status = ?, motivo_perda = ?, nota = ?, primeiro_contato_em = ?, atualizado_por = ?, atualizado_em = ? WHERE id = ?")
				.params(java.util.Arrays.asList(status, motivo, nota, primeiroContato, membro, agora, id)).update();
	}

	boolean apagar(long id) {
		return jdbc.sql("DELETE FROM equipe.lead WHERE id = ?").param(id).update() > 0;
	}

	/** A retenção (LD5): apaga o que não é atualizado desde {@code corte}. */
	int apagarAtualizadosAntesDe(OffsetDateTime corte) {
		return jdbc.sql("DELETE FROM equipe.lead WHERE atualizado_em < ?").param(corte).update();
	}

	long novos() {
		return jdbc.sql("SELECT count(*) FROM equipe.lead WHERE status = 'novo'").query(Long.class).single();
	}

	long contar(Filtro f) {
		var onde = new ArrayList<Object>();
		String sql = "SELECT count(*) FROM equipe.lead" + condicao(f, onde);
		return jdbc.sql(sql).params(onde).query(Long.class).single();
	}

	List<Lead> listar(Filtro f, int limite, int deslocamento) {
		var onde = new ArrayList<Object>();
		String sql = "SELECT " + COLUNAS + " FROM equipe.lead" + condicao(f, onde) + " ORDER BY atualizado_em DESC, id DESC LIMIT ? OFFSET ?";
		onde.add(limite);
		onde.add(deslocamento);
		return jdbc.sql(sql).params(onde).query(RepositorioDeLeads::ler).list();
	}

	private static String condicao(Filtro f, List<Object> parametros) {
		var partes = new ArrayList<String>();
		if (!f.status().isEmpty()) {
			partes.add("status = ANY (?::text[])");
			parametros.add(f.status().toArray(new String[0]));
		}
		if (f.nicho() != null) {
			partes.add("nicho = ?");
			parametros.add(f.nicho());
		}
		if (f.desde() != null) {
			partes.add("atualizado_em >= ?");
			parametros.add(f.desde());
		}
		if (f.busca() != null && !f.busca().isBlank()) {
			// O % e o _ que a pessoa digita valem como texto (escapados com a barra); o número casa só pelos dígitos
			String texto = "%" + f.busca().strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
			String digitos = NumeroDeWhatsapp.soDigitos(f.busca());
			// O número só entra quando a busca é de número: sem letras (fora a máscara) e com pelo menos 4 dígitos; "Maria 2" busca só o nome
			boolean temLetras = f.busca().chars().anyMatch(Character::isLetter);
			if (temLetras || digitos.length() < 4) {
				// Com letras os dígitos não entram na busca do nome ("Maria 2" acha as Marias)
				String doNome = temLetras ? f.busca().replaceAll("[0-9]", "").strip() : f.busca().strip();
				partes.add("nome ILIKE ?");
				parametros.add("%" + doNome.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
			}
			else {
				partes.add("(nome ILIKE ? OR whatsapp LIKE ?)");
				parametros.add(texto);
				parametros.add("%" + digitos + "%");
			}
		}
		return partes.isEmpty() ? "" : " WHERE " + String.join(" AND ", partes);
	}
}
