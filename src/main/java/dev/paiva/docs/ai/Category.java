package dev.paiva.docs.ai;

/**
 * Categorias fixas. Uma lista fechada (em vez de texto livre) deixa a saída do modelo
 * previsível: o schema da saída estruturada só aceita estes valores, então o front pode
 * filtrar e o banco pode agrupar sem lidar com "Contrato", "contratos", "Contrato Social"...
 */
public enum Category {
    contrato,
    nota_fiscal,
    curriculo,
    relatorio,
    artigo,
    juridico,
    financeiro,
    documento_pessoal,
    manual,
    outro
}
