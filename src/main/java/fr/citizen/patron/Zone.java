package fr.citizen.patron;

import net.minecraft.core.BlockPos;

/** Bâtiment d'une entreprise : un pavé (intérieur) dans une dimension. */
public final class Zone {
    public String name;
    public String dimension;
    public int minX, minY, minZ, maxX, maxY, maxZ;
    /** Matricule Citizen Economy (E-0003). */
    public String company;
    /** Nom de l'entreprise au moment de la création (affichage seulement). */
    public String companyName;
    /** Si vrai, les simples employés peuvent aussi aménager. */
    public boolean employees;

    public Zone() { }

    public Zone(String name, String dimension, BlockPos a, BlockPos b, String company, String companyName) {
        this.name = name;
        this.dimension = dimension;
        setBox(a, b);
        this.company = company;
        this.companyName = companyName;
    }

    public void setBox(BlockPos a, BlockPos b) {
        minX = Math.min(a.getX(), b.getX()); maxX = Math.max(a.getX(), b.getX());
        minY = Math.min(a.getY(), b.getY()); maxY = Math.max(a.getY(), b.getY());
        minZ = Math.min(a.getZ(), b.getZ()); maxZ = Math.max(a.getZ(), b.getZ());
    }

    public boolean contains(String dim, int x, int y, int z) {
        return dimension.equals(dim) && x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public long volume() { return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1); }

    public String boxText() {
        return "(" + minX + ", " + minY + ", " + minZ + ") → (" + maxX + ", " + maxY + ", " + maxZ + ")";
    }

    public double distanceSqTo(double x, double y, double z) {
        double dx = Math.max(Math.max(minX - x, 0), x - (maxX + 1));
        double dy = Math.max(Math.max(minY - y, 0), y - (maxY + 1));
        double dz = Math.max(Math.max(minZ - z, 0), z - (maxZ + 1));
        return dx * dx + dy * dy + dz * dz;
    }
}
